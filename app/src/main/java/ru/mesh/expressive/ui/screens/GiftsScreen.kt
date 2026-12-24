package ru.mesh.expressive.ui.screens

import ru.mesh.expressive.ui.components.ExpressiveIconButton

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import ru.mesh.expressive.data.model.RewardItem
import ru.mesh.expressive.data.model.WorkExecutionStatus
import ru.mesh.expressive.data.model.WorkItem
import ru.mesh.expressive.data.repository.CdzQuestRestFetcher
import ru.mesh.expressive.feature.cdz.CdzMagicAutoSession
import ru.mesh.expressive.service.CdzBackgroundSolveService
import ru.mesh.expressive.ui.components.CdzAnswerParser
import ru.mesh.expressive.ui.components.CdzBgCollageJsonDialog
import ru.mesh.expressive.ui.components.ExpressiveEmptyState
import ru.mesh.expressive.ui.components.ExpressivePullToRefreshBox
import ru.mesh.expressive.ui.components.M3CircularWavyLoader
import ru.mesh.expressive.ui.components.M3ConnectedButtonGroup
import ru.mesh.expressive.ui.components.M3WavyProgressIndicator
import ru.mesh.expressive.ui.theme.*
import ru.mesh.expressive.ui.viewmodel.MeshMainViewModel
import ru.mesh.expressive.util.CdzMultiQuestHelper
import ru.mesh.expressive.util.CdzSavedPackageResult
import ru.mesh.expressive.util.QuestPackEntry
import ru.mesh.expressive.util.isMeshNativeCdzUrl

enum class GiftsTabMode(val label: String) {
    SHOWCASE("Витрина"),
    FEED("Лента"),
    LEADERBOARD("Рейтинг")
}

enum class FeedFilterMode(val label: String) {
    ALL_SCHOOL("Вся школа"),
    MINE("Связанное со мной"),
    BY_PERSON("По человеку (PID)")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GiftsScreen(viewModel: MeshMainViewModel) {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.onSurface.luminance() > 0.5f
    val scoreGreenColor = if (isDark) ScoreGreenDark else ScoreGreenLight
    val scoreGreenContainerColor = if (isDark) ScoreGreenContainerDark else ScoreGreenContainerLight

    val gamification by viewModel.gamificationProfile.collectAsState()
    val rewards by viewModel.rewards.collectAsState()
    val profileRewards by viewModel.profileRewards.collectAsState()
    val works by viewModel.works.collectAsState()
    val hideCompletedQuests by viewModel.hideCompletedQuests.collectAsState()
    val displayedWorks = remember(works, hideCompletedQuests) {
        if (hideCompletedQuests) works.filter { !it.isCompleted } else works
    }
    val starLeaders by viewModel.starLeaders.collectAsState()
    val classmates by viewModel.classmates.collectAsState()
    val studentProfile by viewModel.studentProfile.collectAsState()
    val isAutoCompleting by viewModel.isAutoCompleting.collectAsState()
    val busyWorkId by viewModel.busyWorkId.collectAsState()
    val isRefreshing by viewModel.isRefreshing.collectAsState()
    val customFeed by viewModel.customFeedItems.collectAsState()
    val isFeedLoading by viewModel.isFeedLoading.collectAsState()
    val collectedQuestEntries by viewModel.collectedQuestEntries.collectAsState()
    val questPackStatus by viewModel.questPackStatusMessage.collectAsState()
    val scope = rememberCoroutineScope()

    var activeTab by remember { mutableStateOf(GiftsTabMode.SHOWCASE) }
    var autoResultDialogText by remember { mutableStateOf<String?>(null) }
    var claimResultDialogText by remember { mutableStateOf<String?>(null) }
    var selectedQuestIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isBuildingPackCollage by remember { mutableStateOf(false) }
    var isCollectingRestQuests by remember { mutableStateOf(false) }
    var restCollectProgressText by remember { mutableStateOf<String?>(null) }
    var restCollectJob by remember { mutableStateOf<Job?>(null) }
    var showMultiAnswersDialog by remember { mutableStateOf(false) }
    var multiAnswersDraft by remember { mutableStateOf("") }
    var multiPackResult by remember { mutableStateOf<CdzSavedPackageResult?>(null) }

    var magicQuestRunning by remember { mutableStateOf(false) }
    var magicQuestProgressText by remember { mutableStateOf<String?>(null) }
    var bgCollageDialogTargetWorks by remember { mutableStateOf<List<WorkItem>?>(null) }
    var cachedGiftsBgItems by remember { mutableStateOf<List<CdzBackgroundSolveService.BgCdzWorkItem>?>(null) }
    var isPreparingGiftsBgCollage by remember { mutableStateOf(false) }
    var isClaimingAllRewards by remember { mutableStateOf(false) }
    var claimAllProgressText by remember { mutableStateOf<String?>(null) }

    suspend fun resolveBgStarQuestItems(targetWorks: List<WorkItem>): List<CdzBackgroundSolveService.BgCdzWorkItem> {
        val collectedUrlByWorkId = collectedQuestEntries
            .filter { it.launchUrl.isNotBlank() }
            .associate { it.workId to it.launchUrl }
        val bgItems = mutableListOf<CdzBackgroundSolveService.BgCdzWorkItem>()
        for (work in targetWorks) {
            val cachedUrl = collectedUrlByWorkId[work.id]
            val resolvedUrl = if (!cachedUrl.isNullOrBlank()) {
                cachedUrl
            } else {
                withContext(Dispatchers.IO) {
                    viewModel.repository.launchGamificationWork(work).getOrNull()
                }
            }
            val url = resolvedUrl?.trim().orEmpty()
            if (url.isNotBlank() && isMeshNativeCdzUrl(url)) {
                val resolvedTitle = work.title.ifBlank { "Задание за звёзды" }
                val resolvedSubject = work.title.trim().ifBlank {
                    work.materials?.firstOrNull()?.title?.trim().orEmpty()
                }.take(64)
                bgItems.add(
                    CdzBackgroundSolveService.BgCdzWorkItem(
                        title = resolvedTitle,
                        url = url,
                        isGiftQuest = true,
                        subject = resolvedSubject,
                    )
                )
            }
        }
        return bgItems
    }

    fun claimAllPendingRewards() {
        if (isClaimingAllRewards) return
        val pendingWorks = viewModel.works.value.filter { it.status == WorkExecutionStatus.PENDING }
        if (pendingWorks.isEmpty()) {
            Toast.makeText(context, "Нет доступных наград для получения", Toast.LENGTH_SHORT).show()
            return
        }
        isClaimingAllRewards = true
        claimAllProgressText = "Собираем награды: 0/${pendingWorks.size}..."
        scope.launch {
            var claimedCount = 0
            var totalStars = 0
            try {
                pendingWorks.forEachIndexed { idx, work ->
                    claimAllProgressText = "Собираем награду ${idx + 1}/${pendingWorks.size}..."
                    val res = withContext(Dispatchers.IO) {
                        viewModel.repository.claimWorkPoints(work)
                    }
                    res.onSuccess { stars ->
                        claimedCount++
                        totalStars += stars
                    }
                }
                withContext(Dispatchers.IO) {
                    viewModel.repository.refreshGamificationWorks()
                }
                val msg = if (claimedCount > 0) {
                    "Собрано наград: $claimedCount (+$totalStars ★)"
                } else {
                    "Не удалось получить награды — попробуйте чуть позже"
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            } catch (_: CancellationException) {
                Toast.makeText(context, "Сбор наград остановлен", Toast.LENGTH_SHORT).show()
            } finally {
                isClaimingAllRewards = false
                claimAllProgressText = null
            }
        }
    }

    fun startMagicQuestBatch(entries: List<QuestPackEntry>) {
        val matched = entries.filter { it.prefilledAnswersText.isNotBlank() }
        if (matched.isEmpty()) {
            Toast.makeText(context, "Нет тестов с заполненными ответами", Toast.LENGTH_SHORT).show()
            return
        }
        magicQuestRunning = true

        fun launchStep(idx: Int) {
            if (!magicQuestRunning || idx >= matched.size) {
                CdzMagicAutoSession.disarm()
                magicQuestRunning = false
                magicQuestProgressText = null
                viewModel.closeCdzSolve()
                scope.launch {
                    withContext(Dispatchers.IO) {
                        viewModel.repository.refreshGamificationWorks()
                    }
                    delay(450L)
                    val claimableNow = viewModel.works.value.count { it.status == WorkExecutionStatus.PENDING }
                    if (claimableNow > 0) {
                        Toast.makeText(
                            context,
                            "Автосдача завершена (${matched.size})! Собираем награды ($claimableNow)...",
                            Toast.LENGTH_LONG,
                        ).show()
                        claimAllPendingRewards()
                    } else {
                        Toast.makeText(
                            context,
                            "Магическая автосдача завершена (${matched.size} тестов)",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
                return
            }
            val entry = matched[idx]
            magicQuestProgressText = "Задание ${idx + 1}/${matched.size} — автосдача (${entry.title})..."
            CdzMagicAutoSession.armQuestAutoAdvance(
                onCompleted = {
                    scope.launch {
                        viewModel.closeCdzSolve()
                        delay(350L)
                        launchStep(idx + 1)
                    }
                },
                onCancelled = {
                    magicQuestRunning = false
                    magicQuestProgressText = null
                    Toast.makeText(context, "Магическая автосдача остановлена", Toast.LENGTH_SHORT).show()
                },
            )
            viewModel.openCollectedQuestWithAnswers(entry) { err ->
                Toast.makeText(context, "Тест ${idx + 1}: $err", Toast.LENGTH_SHORT).show()
                scope.launch {
                    delay(250L)
                    launchStep(idx + 1)
                }
            }
        }

        launchStep(0)
    }

    LaunchedEffect(questPackStatus) {
        val msg = questPackStatus ?: return@LaunchedEffect
        if (!isCollectingRestQuests) {
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
        viewModel.clearQuestPackStatus()
    }

    var feedFilter by remember { mutableStateOf(FeedFilterMode.ALL_SCHOOL) }
    var selectedPersonPid by remember { mutableStateOf<Long?>(null) }
    var customPidText by remember { mutableStateOf("") }

    LaunchedEffect(feedFilter, selectedPersonPid, customPidText) {
        when (feedFilter) {
            FeedFilterMode.ALL_SCHOOL -> {
                viewModel.clearCustomFeed()
            }
            FeedFilterMode.MINE -> {
                viewModel.loadPersonalFeed()
            }
            FeedFilterMode.BY_PERSON -> {
                val manualPid = customPidText.trim().toLongOrNull()
                val targetPid = selectedPersonPid ?: manualPid
                if (targetPid != null && targetPid > 0) {
                    viewModel.loadPersonFeedByPid(targetPid)
                } else {
                    viewModel.clearCustomFeed()
                }
            }
        }
    }

    val uncompletedWorksCount = works.count { !it.isCompleted }
    val readyToClaimCount = works.count { it.status == WorkExecutionStatus.PENDING }

    val myPid = gamification.id ?: studentProfile.personId
    val myFirstName = studentProfile.firstName
    val myLastName = studentProfile.lastName
    val myGamifId = gamification.gamificationId

    val filteredFeed = remember(profileRewards, customFeed, feedFilter, selectedPersonPid, customPidText, myPid, myFirstName, myLastName, myGamifId) {
        when (feedFilter) {
            FeedFilterMode.ALL_SCHOOL -> profileRewards
            FeedFilterMode.MINE -> {
                customFeed ?: profileRewards.filter { item ->
                    val fromMe = (myPid > 0 && item.from?.id == myPid) ||
                            (myFirstName.isNotBlank() && item.from?.firstName.equals(myFirstName, ignoreCase = true)) ||
                            (!myGamifId.isNullOrBlank() && item.from?.gamificationId.equals(myGamifId, ignoreCase = true))
                    val toMe = (myPid > 0 && item.to?.id == myPid) ||
                            (myFirstName.isNotBlank() && item.to?.firstName.equals(myFirstName, ignoreCase = true)) ||
                            (!myGamifId.isNullOrBlank() && item.to?.gamificationId.equals(myGamifId, ignoreCase = true))
                    fromMe || toMe
                }
            }
            FeedFilterMode.BY_PERSON -> {
                if (customFeed != null) {
                    customFeed!!
                } else {
                    val manualPid = customPidText.trim().toLongOrNull()
                    val targetPid = selectedPersonPid ?: manualPid
                    val query = customPidText.trim()

                    if (targetPid != null && targetPid > 0) {
                        profileRewards.filter { item ->
                            item.from?.id == targetPid || item.to?.id == targetPid
                        }
                    } else if (query.isNotBlank()) {
                        profileRewards.filter { item ->
                            item.from?.firstName?.contains(query, ignoreCase = true) == true ||
                            item.from?.lastName?.contains(query, ignoreCase = true) == true ||
                            item.to?.firstName?.contains(query, ignoreCase = true) == true ||
                            item.to?.lastName?.contains(query, ignoreCase = true) == true ||
                            item.from?.gamificationId?.contains(query, ignoreCase = true) == true ||
                            item.to?.gamificationId?.contains(query, ignoreCase = true) == true
                        }
                    } else {
                        emptyList()
                    }
                }
            }
        }
    }

    ExpressivePullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.refreshData() },
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 104.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
        ) {
            // 1. Stars Balance & Level Hero Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Баланс звезд",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (gamification.infiniteStarsOverride) "∞" else "${gamification.coinsCount}",
                                        style = MaterialTheme.typography.headlineLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.Star,
                                        contentDescription = null,
                                        tint = StarGold,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }

                            // Daily Gift Button
                            Button(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    viewModel.claimDailyGift { message ->
                                        claimResultDialogText = message
                                    }
                                },
                                enabled = gamification.dailyGiftAvailable,
                                shape = PillShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (gamification.dailyGiftAvailable) StarGold else MaterialTheme.colorScheme.surfaceContainerHighest,
                                    contentColor = if (gamification.dailyGiftAvailable) Color(0xFF1D1B20) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            ) {
                                Icon(
                                    imageVector = if (gamification.dailyGiftAvailable) Icons.Rounded.CardGiftcard else Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (gamification.dailyGiftAvailable) "+150 звезд" else "Получено")
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Уровень ${gamification.level}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "${gamification.currentXp} / ${gamification.nextLevelXp} XP",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        M3WavyProgressIndicator(
                            progress = (gamification.currentXp.toFloat() / gamification.nextLevelXp.toFloat()).coerceIn(0f, 1f),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                    }
                }
            }

            // 2. Tab Selector
            item {
                M3ConnectedButtonGroup(
                    items = GiftsTabMode.entries,
                    selectedItem = activeTab,
                    onItemSelected = { tab -> activeTab = tab },
                    label = { it.label },
                    icon = { tab ->
                        when (tab) {
                            GiftsTabMode.SHOWCASE -> Icons.Rounded.CardGiftcard
                            GiftsTabMode.FEED -> Icons.Rounded.DynamicFeed
                            GiftsTabMode.LEADERBOARD -> Icons.Rounded.EmojiEvents
                        }
                    },
                    scrollable = false
                )
            }

            when (activeTab) {
                GiftsTabMode.SHOWCASE -> {
                    // Send Gift Hero Banner
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(50.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.secondary),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CardGiftcard,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondary,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Column {
                                        Text(
                                            text = "Подарить подарок",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Text(
                                            text = "Порадуйте друзей и одноклассников",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                        )
                                    }
                                }

                                Button(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        viewModel.openGiftSend()
                                    },
                                    shape = PillShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.secondary,
                                        contentColor = MaterialTheme.colorScheme.onSecondary
                                    )
                                ) {
                                    Text("Подарить")
                                }
                            }
                        }
                    }

                    // Showcase Section Title
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Витрина подарков",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${rewards.size} подарков",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // 2-Column Grid of Real Animated Gifts
                    val giftPairs = rewards.chunked(2)
                    items(giftPairs) { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            pair.forEach { gift ->
                                Box(modifier = Modifier.weight(1f)) {
                                    ShowcaseGiftCard(
                                        gift = gift,
                                        onSendClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.openGiftSend(gift = gift)
                                        }
                                    )
                                }
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    // Quests & Tasks Section
                    item {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Задания за звезды",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Quests Pack & Auto-Claim Card
                    item {
                        val incompleteWorks = remember(works) {
                            works.filter { it.status == WorkExecutionStatus.INCOMPLETE }
                        }
                        val validSelectedIds = remember(selectedQuestIds, incompleteWorks) {
                            val incompleteIdSet = incompleteWorks.map { it.id }.toSet()
                            selectedQuestIds.intersect(incompleteIdSet)
                        }
                        val worksToCollect = remember(validSelectedIds, incompleteWorks) {
                            if (validSelectedIds.isNotEmpty()) {
                                incompleteWorks.filter { it.id in validSelectedIds }
                            } else {
                                incompleteWorks
                            }
                        }

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = ExpressiveCardShape,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Задания за звезды: Пакет тестов",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                        Text(
                                            text = buildString {
                                                append("Доступно: $uncompletedWorksCount · Собрано в пакет: ${collectedQuestEntries.size}")
                                                if (readyToClaimCount > 0) append(" · К получению: $readyToClaimCount")
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                                        )
                                    }

                                    if (isAutoCompleting || isClaimingAllRewards) {
                                        M3CircularWavyLoader(size = 32.dp, color = MaterialTheme.colorScheme.tertiary)
                                    }
                                }

                                if (!isAutoCompleting && !isClaimingAllRewards && readyToClaimCount > 0) {
                                    Button(
                                        onClick = { claimAllPendingRewards() },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = PillShape,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = StarGold,
                                            contentColor = Color(0xFF2B2100)
                                        )
                                    ) {
                                        Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Собрать все доступные награды ($readyToClaimCount)",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                AnimatedVisibility(visible = isClaimingAllRewards && !claimAllProgressText.isNullOrBlank()) {
                                    Surface(
                                        shape = PillShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            M3CircularWavyLoader(
                                                size = 18.dp,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                            Text(
                                                text = claimAllProgressText.orEmpty(),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }

                                AnimatedVisibility(visible = magicQuestRunning && !magicQuestProgressText.isNullOrBlank()) {
                                    Surface(
                                        shape = PillShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            M3CircularWavyLoader(
                                                size = 20.dp,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            Text(
                                                text = magicQuestProgressText.orEmpty(),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            TextButton(
                                                onClick = {
                                                    magicQuestRunning = false
                                                    magicQuestProgressText = null
                                                    CdzMagicAutoSession.disarm()
                                                    viewModel.closeCdzSolve()
                                                },
                                                shape = PillShape,
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                modifier = Modifier.height(28.dp)
                                            ) {
                                                Text("Стоп", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }

                                if (incompleteWorks.isNotEmpty()) {
                                    Button(
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            cachedGiftsBgItems = null
                                            bgCollageDialogTargetWorks = worksToCollect
                                        },
                                        enabled = !isCollectingRestQuests && !magicQuestRunning && worksToCollect.isNotEmpty(),
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = PillShape,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesomeMotion,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Коллажи + JSON (в фоне · 100%)",
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    @OptIn(ExperimentalLayoutApi::class)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilterChip(
                                            selected = validSelectedIds.size == incompleteWorks.size && incompleteWorks.isNotEmpty(),
                                            onClick = {
                                                selectedQuestIds = if (validSelectedIds.size == incompleteWorks.size) {
                                                    emptySet()
                                                } else {
                                                    incompleteWorks.map { it.id }.toSet()
                                                }
                                            },
                                            enabled = !isCollectingRestQuests,
                                            label = {
                                                Text(
                                                    if (validSelectedIds.size == incompleteWorks.size) "Снять все"
                                                    else "Выбрать все (${incompleteWorks.size})"
                                                )
                                            },
                                            shape = PillShape
                                        )
                                        Button(
                                            onClick = {
                                                if (isCollectingRestQuests || worksToCollect.isEmpty() || busyWorkId != null) return@Button
                                                isCollectingRestQuests = true
                                                restCollectProgressText = "Читаем через REST: 0/${worksToCollect.size}..."
                                                restCollectJob = scope.launch {
                                                    try {
                                                        val fetchResult = CdzQuestRestFetcher.fetch(
                                                            context = context,
                                                            sessionManager = viewModel.sessionManager,
                                                            works = worksToCollect,
                                                            launchWork = { work -> viewModel.repository.launchGamificationWork(work) },
                                                            onProgress = { progressMsg ->
                                                                withContext(Dispatchers.Main.immediate) {
                                                                    restCollectProgressText = progressMsg
                                                                }
                                                            },
                                                            onEntryCollected = { entry ->
                                                                withContext(Dispatchers.Main.immediate) {
                                                                    viewModel.recordCollectedQuestEntryAndAdvance(entry)
                                                                    viewModel.clearQuestPackStatus()
                                                                }
                                                            }
                                                        )
                                                        viewModel.clearQuestPackStatus()
                                                        isCollectingRestQuests = false
                                                        restCollectProgressText = null
                                                        restCollectJob = null

                                                        val restCount = fetchResult.collectedEntries.size
                                                        val fallbackWorks = fetchResult.fallbackWebViewWorks
                                                        if (fallbackWorks.isNotEmpty()) {
                                                            val summary = when {
                                                                restCount > 0 ->
                                                                    "Через REST собрано: $restCount. Открываем WebView для оставшихся (${fallbackWorks.size})"
                                                                fetchResult.requiresEomAuth ->
                                                                    "Требуется сессия Библиотеки МЭШ — открываем WebView (${fallbackWorks.size})"
                                                                else ->
                                                                    "Открываем сбор через WebView (${fallbackWorks.size})"
                                                            }
                                                            Toast.makeText(context, summary, Toast.LENGTH_SHORT).show()
                                                            viewModel.startQuestPackCollection(fallbackWorks) { err ->
                                                                Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                                            }
                                                        } else if (restCount > 0) {
                                                            val suffix = when {
                                                                restCount % 10 == 1 && restCount % 100 != 11 -> "тест"
                                                                restCount % 10 in 2..4 && restCount % 100 !in 12..14 -> "теста"
                                                                else -> "тестов"
                                                            }
                                                            Toast.makeText(
                                                                context,
                                                                "Собрано через REST: $restCount $suffix",
                                                                Toast.LENGTH_LONG
                                                            ).show()
                                                        } else if (fetchResult.errors.isNotEmpty()) {
                                                            Toast.makeText(context, fetchResult.errors.first(), Toast.LENGTH_LONG).show()
                                                        } else {
                                                            Toast.makeText(context, "Не найдено доступных заданий для сбора", Toast.LENGTH_SHORT).show()
                                                        }
                                                    } catch (_: CancellationException) {
                                                        viewModel.clearQuestPackStatus()
                                                        Toast.makeText(context, "Сбор через REST остановлен", Toast.LENGTH_SHORT).show()
                                                    } finally {
                                                        isCollectingRestQuests = false
                                                        restCollectProgressText = null
                                                        restCollectJob = null
                                                    }
                                                }
                                            },
                                            enabled = worksToCollect.isNotEmpty() && busyWorkId == null && !isCollectingRestQuests,
                                            shape = PillShape
                                        ) {
                                            if (isCollectingRestQuests) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Сбор REST...")
                                            } else {
                                                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Собрать тесты (${worksToCollect.size})")
                                            }
                                        }
                                    }
                                }

                                AnimatedVisibility(visible = isCollectingRestQuests && !restCollectProgressText.isNullOrBlank()) {
                                    Surface(
                                        shape = PillShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            M3CircularWavyLoader(
                                                size = 20.dp,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                            Text(
                                                text = restCollectProgressText.orEmpty(),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            TextButton(
                                                onClick = { restCollectJob?.cancel() },
                                                shape = PillShape,
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                modifier = Modifier.height(28.dp)
                                            ) {
                                                Text("Стоп", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }

                                if (collectedQuestEntries.isNotEmpty()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.2f))

                                    val matchedPrefillEntries = remember(collectedQuestEntries) {
                                        collectedQuestEntries.filter { it.prefilledAnswersText.isNotBlank() }
                                    }

                                    @OptIn(ExperimentalLayoutApi::class)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (matchedPrefillEntries.isNotEmpty()) {
                                            Button(
                                                onClick = { startMagicQuestBatch(matchedPrefillEntries) },
                                                enabled = !magicQuestRunning && !isCollectingRestQuests,
                                                shape = PillShape,
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = MaterialTheme.colorScheme.tertiary,
                                                    contentColor = MaterialTheme.colorScheme.onTertiary
                                                )
                                            ) {
                                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text("Вставить и сдать всё (${matchedPrefillEntries.size})")
                                            }
                                        }

                                        FilledTonalButton(
                                            onClick = {
                                                if (!isBuildingPackCollage) {
                                                    isBuildingPackCollage = true
                                                    scope.launch {
                                                        try {
                                                            val res = withContext(Dispatchers.IO) {
                                                                CdzMultiQuestHelper.buildAndSaveMultiQuestCollagePackage(
                                                                    context = context,
                                                                    entries = collectedQuestEntries
                                                                )
                                                            }
                                                            res.onSuccess { pkg ->
                                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                                cm.setPrimaryClip(ClipData.newPlainText("Пакет тестов МЭШ", pkg.promptText))
                                                                multiPackResult = pkg
                                                            }.onFailure { err ->
                                                                Toast.makeText(context, err.message ?: "Ошибка создания коллажа", Toast.LENGTH_SHORT).show()
                                                            }
                                                        } finally {
                                                            isBuildingPackCollage = false
                                                        }
                                                    }
                                                }
                                            },
                                            enabled = !isBuildingPackCollage && !isCollectingRestQuests,
                                            shape = PillShape
                                        ) {
                                            if (isBuildingPackCollage) {
                                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            } else {
                                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                            }
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Коллажи + промпт (${collectedQuestEntries.size})")
                                        }

                                        Button(
                                            onClick = {
                                                if (multiAnswersDraft.isBlank()) {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                    val clipTxt = cm.primaryClip?.takeIf { it.itemCount > 0 }
                                                        ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                                    if (clipTxt.isNotBlank()) multiAnswersDraft = clipTxt
                                                }
                                                showMultiAnswersDialog = true
                                            },
                                            shape = PillShape
                                        ) {
                                            Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Вставить ответы по тестам")
                                        }

                                        TextButton(
                                            onClick = { viewModel.clearQuestPack() },
                                            enabled = !isCollectingRestQuests,
                                            shape = PillShape
                                        ) {
                                            Text("Очистить")
                                        }
                                    }

                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        collectedQuestEntries.forEachIndexed { idx, entry ->
                                            val parsedCount = remember(entry.prefilledAnswersText) {
                                                if (entry.prefilledAnswersText.isBlank()) 0
                                                else CdzAnswerParser.parseAnswers(entry.prefilledAnswersText).size
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.92f),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = "Тест ${idx + 1}: ${entry.title}",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = if (parsedCount > 0) {
                                                                "Заданий: ${entry.taskCount} · Готово ответов: $parsedCount"
                                                            } else {
                                                                "Заданий: ${entry.taskCount} · Фото: ${entry.images.size}"
                                                            },
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = if (parsedCount > 0) scoreGreenColor else MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        FilledTonalButton(
                                                            onClick = {
                                                                if (entry.prefilledAnswersText.isNotBlank()) {
                                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                                    cm.setPrimaryClip(
                                                                        ClipData.newPlainText("Ответы: ${entry.title}", entry.prefilledAnswersText)
                                                                    )
                                                                }
                                                                viewModel.openCollectedQuestWithAnswers(entry) { err ->
                                                                    Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                                                }
                                                            },
                                                            shape = PillShape,
                                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                            modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                                                        ) {
                                                            Text(
                                                                text = if (parsedCount > 0) "Вставить и сдать" else "Открыть",
                                                                style = MaterialTheme.typography.labelSmall
                                                            )
                                                        }
                                                        IconButton(
                                                            onClick = { viewModel.removeCollectedQuestEntry(entry.workId) },
                                                            modifier = Modifier.size(28.dp)
                                                        ) {
                                                            Icon(
                                                                Icons.Rounded.Close,
                                                                contentDescription = "Убрать из пакета",
                                                                modifier = Modifier.size(16.dp)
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
                    }

                    // List of Quests
                    if (displayedWorks.isEmpty()) {
                        item {
                            ExpressiveEmptyState(
                                title = "Заданий пока нет",
                                subtitle = if (hideCompletedQuests && works.isNotEmpty()) "Все выполненные задания скрыты настройкой" else "Новые задания за звезды появятся при появлении ЦДЗ",
                                icon = Icons.Rounded.Star
                            )
                        }
                    } else {
                        items(displayedWorks, key = { it.id }) { work ->
                            val workStatus = work.status
                            val isBusy = busyWorkId == work.id
                            val onWorkClick: () -> Unit = {
                                if (!isBusy) {
                                    when (workStatus) {
                                        WorkExecutionStatus.INCOMPLETE -> {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.startGamificationWork(work) { err ->
                                                android.widget.Toast.makeText(context, err, android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        WorkExecutionStatus.PENDING -> {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            viewModel.claimGamificationWorkPoints(work) { _, msg ->
                                                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        WorkExecutionStatus.COMPLETED -> Unit
                                    }
                                }
                            }
                            Card(
                                onClick = onWorkClick,
                                enabled = workStatus != WorkExecutionStatus.COMPLETED && !isBusy && !isCollectingRestQuests,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    if (workStatus == WorkExecutionStatus.INCOMPLETE) {
                                        Checkbox(
                                            checked = work.id in selectedQuestIds,
                                            enabled = !isCollectingRestQuests,
                                            onCheckedChange = { checked ->
                                                selectedQuestIds = if (checked) {
                                                    selectedQuestIds + work.id
                                                } else {
                                                    selectedQuestIds - work.id
                                                }
                                            },
                                            modifier = Modifier.padding(end = 6.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        work.periodLabel?.let { badge ->
                                            Surface(
                                                shape = PillShape,
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                                modifier = Modifier.padding(bottom = 4.dp)
                                            ) {
                                                Text(
                                                    text = badge,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = work.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (!work.description.isNullOrBlank()) {
                                            Text(
                                                text = work.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(12.dp))

                                    if (isBusy) {
                                        M3CircularWavyLoader(size = 24.dp, color = MaterialTheme.colorScheme.primary)
                                    } else {
                                        when (workStatus) {
                                            WorkExecutionStatus.COMPLETED -> {
                                                Surface(
                                                    shape = PillShape,
                                                    color = scoreGreenContainerColor
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Check,
                                                            contentDescription = null,
                                                            tint = scoreGreenColor,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text(
                                                            text = "Сдано",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = scoreGreenColor
                                                        )
                                                    }
                                                }
                                            }
                                            WorkExecutionStatus.PENDING -> {
                                                Surface(
                                                    shape = PillShape,
                                                    color = scoreGreenContainerColor
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Star,
                                                            contentDescription = null,
                                                            tint = StarGold,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text(
                                                            text = "Забрать +${work.rewardStars}",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.Bold,
                                                            color = scoreGreenColor
                                                        )
                                                    }
                                                }
                                            }
                                            WorkExecutionStatus.INCOMPLETE -> {
                                                Surface(
                                                    shape = PillShape,
                                                    color = MaterialTheme.colorScheme.secondaryContainer
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.PlayArrow,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(4.dp))
                                                        Text(
                                                            text = "Начать +${work.rewardStars}",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.Bold,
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
                    }

                    // Developer Infinite Stars Toggle
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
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
                                        text = "Режим бесконечных звезд",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Разблокирует неограниченную отправку подарков",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                ru.mesh.expressive.ui.components.ExpressiveSwitch(
                                    checked = gamification.infiniteStarsOverride,
                                    onCheckedChange = { viewModel.toggleInfiniteStars(it) }
                                )
                            }
                        }
                    }
                }

                GiftsTabMode.FEED -> {
                    // 1. Фильтры ленты
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FeedFilterMode.values().forEach { mode ->
                                val isSelected = feedFilter == mode
                                FilterChip(
                                    selected = isSelected,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        feedFilter = mode
                                    },
                                    label = {
                                        Text(
                                            text = mode.label,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    leadingIcon = {
                                        when (mode) {
                                            FeedFilterMode.ALL_SCHOOL -> Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                                            FeedFilterMode.MINE -> Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                                            FeedFilterMode.BY_PERSON -> Icon(Icons.Rounded.Group, contentDescription = null, modifier = Modifier.size(18.dp))
                                        }
                                    },
                                    shape = PillShape,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                )
                            }
                        }
                    }

                    // 2. Выбор человека / одноклассника / ввод PID
                    if (feedFilter == FeedFilterMode.BY_PERSON) {
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Выбор человека (свой класс или PID)",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )

                                    if (classmates.isNotEmpty()) {
                                        Text(
                                            text = "Одноклассники:",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            FilterChip(
                                                selected = selectedPersonPid == null && customPidText.isBlank(),
                                                onClick = {
                                                    selectedPersonPid = null
                                                    customPidText = ""
                                                },
                                                label = { Text("Все") },
                                                shape = PillShape
                                            )

                                            classmates.forEach { mate ->
                                                val isPicked = (selectedPersonPid != null && selectedPersonPid == mate.profileId) ||
                                                               (customPidText.isNotBlank() && customPidText == mate.profileId.toString())
                                                FilterChip(
                                                    selected = isPicked,
                                                    onClick = {
                                                        if (isPicked) {
                                                            selectedPersonPid = null
                                                            customPidText = ""
                                                        } else {
                                                            selectedPersonPid = mate.profileId
                                                            customPidText = if (mate.profileId > 0) mate.profileId.toString() else mate.firstName
                                                        }
                                                    },
                                                    leadingIcon = if (isPicked) {
                                                        { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                                    } else null,
                                                    label = {
                                                        Text("${mate.firstName} ${mate.lastName.take(1)}.")
                                                    },
                                                    shape = PillShape,
                                                    colors = FilterChipDefaults.filterChipColors(
                                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                )
                                            }
                                        }
                                    }

                                    OutlinedTextField(
                                        value = customPidText,
                                        onValueChange = { newText ->
                                            customPidText = newText
                                            selectedPersonPid = newText.trim().toLongOrNull()
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        placeholder = { Text("Или введите PID / имя вручную...") },
                                        leadingIcon = {
                                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                                        },
                                        trailingIcon = {
                                            if (customPidText.isNotBlank()) {
                                                ExpressiveIconButton(tooltipText = "Очистить", onClick = {
                                                    customPidText = ""
                                                    selectedPersonPid = null
                                                }) {
                                                    Icon(Icons.Rounded.Close, contentDescription = "Очистить", modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        },
                                        singleLine = true,
                                        shape = PillShape
                                    )
                                }
                            }
                        }
                    }

                    if (isFeedLoading) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                M3CircularWavyLoader(
                                    size = 44.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    } else if (filteredFeed.isEmpty()) {
                        item {
                            val emptySub = when (feedFilter) {
                                FeedFilterMode.ALL_SCHOOL -> "В школе пока нет активных подарков в ленте"
                                FeedFilterMode.MINE -> "Здесь появятся подарки, отправленные вами или подаренные вам"
                                FeedFilterMode.BY_PERSON -> if (selectedPersonPid == null && customPidText.isBlank()) "Выберите одноклассника выше или введите PID для просмотра истории подарков" else "Для выбранного человека (PID: ${customPidText.ifBlank { "—" }}) подарков в ленте не найдено"
                            }
                            ExpressiveEmptyState(
                                title = "Подарков не найдено",
                                subtitle = emptySub,
                                icon = Icons.Rounded.CardGiftcard
                            )
                        }
                    } else {
                        items(filteredFeed) { gift ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val animUrl = gift.animationUrl ?: gift.imageUrl
                                    Box(
                                        modifier = Modifier
                                            .size(54.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (!animUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = ImageRequest.Builder(context)
                                                    .data(animUrl)
                                                    .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
                                                    .diskCachePolicy(coil.request.CachePolicy.ENABLED)
                                                    .crossfade(false)
                                                    .build(),
                                                contentDescription = gift.name,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.size(46.dp)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.CardGiftcard,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(14.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        val senderName = if (gift.from != null) "${gift.from.firstName} ${gift.from.lastName}." else "Анонимный отправитель"
                                        val recipientName = if (gift.to != null) "${gift.to.firstName} ${gift.to.lastName}." else "Получатель"

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "$senderName → $recipientName",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )

                                            if (gift.sendingMode == "PRIVATE") {
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Surface(
                                                    shape = PillShape,
                                                    color = MaterialTheme.colorScheme.surfaceContainerHighest
                                                ) {
                                                    Text(
                                                        text = "Анонимно",
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(2.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Подарок: ${gift.name}",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )

                                            val fromPid = gift.from?.id
                                            val toPid = gift.to?.id
                                            val pidLabel = if (fromPid != null && toPid != null && fromPid > 0 && toPid > 0) {
                                                "PID: $fromPid → $toPid"
                                            } else if (fromPid != null && fromPid > 0) {
                                                "PID: $fromPid"
                                            } else if (toPid != null && toPid > 0) {
                                                "PID: $toPid"
                                            } else null

                                            if (pidLabel != null) {
                                                Text(
                                                    text = pidLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.outline,
                                                    fontSize = 10.sp,
                                                    maxLines = 1
                                                )
                                            }
                                        }

                                        if (!gift.comment.isNullOrBlank()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = "«${gift.comment}»",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        if (!gift.purchasedAt.isNullOrBlank()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            val formattedDate = if (gift.purchasedAt.length >= 16) {
                                                gift.purchasedAt.substring(0, 10) + " " + gift.purchasedAt.substring(11, 16)
                                            } else gift.purchasedAt
                                            Text(
                                                text = formattedDate,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                GiftsTabMode.LEADERBOARD -> {
                    // Generosity Leaderboard
                    if (starLeaders.isEmpty()) {
                        item {
                            ExpressiveEmptyState(
                                title = "Рейтинг пуст",
                                subtitle = "В этом месяце подарки еще не отправлялись",
                                icon = Icons.Rounded.EmojiEvents
                            )
                        }
                    } else {
                        items(starLeaders) { leader ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (leader.isCurrentUser)
                                        MaterialTheme.colorScheme.primaryContainer
                                    else
                                        MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = when (leader.rank) {
                                                1 -> StarGold
                                                2 -> Color(0xFFC0C0C0)
                                                3 -> Color(0xFFCD7F32)
                                                else -> MaterialTheme.colorScheme.surfaceContainerHighest
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = "${leader.rank}",
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (leader.rank <= 3) Color(0xFF1D1B20) else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.width(12.dp))

                                        Column {
                                            Text(
                                                text = leader.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = if (leader.isCurrentUser) FontWeight.Bold else FontWeight.Medium,
                                                color = if (leader.isCurrentUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = if (leader.gamificationId.isNotEmpty()) "ID: ${leader.gamificationId} • ${leader.className}" else leader.className,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(horizontalAlignment = Alignment.End) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = "${leader.spentStars}",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = StarGold
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Icon(
                                                    imageVector = Icons.Rounded.Star,
                                                    contentDescription = null,
                                                    tint = StarGold,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            Text(
                                                text = "потрачено",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        if (!leader.isCurrentUser && leader.gamificationId.isNotBlank()) {
                                            Spacer(modifier = Modifier.width(8.dp))
                                            ExpressiveIconButton(tooltipText = "Подарить", onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    viewModel.openGiftSend(recipientGamifId = leader.gamificationId)
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CardGiftcard,
                                                    contentDescription = "Подарить",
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
            }
        }
    }

    if (autoResultDialogText != null) {
        AlertDialog(
            onDismissRequest = { autoResultDialogText = null },
            icon = { Icon(Icons.Rounded.DoneAll, contentDescription = null, tint = scoreGreenColor, modifier = Modifier.size(36.dp)) },
            title = { Text("Авто-сдача заданий", fontWeight = FontWeight.Bold) },
            text = { Text(autoResultDialogText!!) },
            confirmButton = {
                Button(onClick = { autoResultDialogText = null }, shape = PillShape) {
                    Text("Готово")
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
        )
    }

    if (claimResultDialogText != null) {
        AlertDialog(
            onDismissRequest = { claimResultDialogText = null },
            icon = { Icon(Icons.Rounded.CardGiftcard, contentDescription = null, tint = StarGold, modifier = Modifier.size(36.dp)) },
            title = { Text("Ежедневный подарок", fontWeight = FontWeight.Bold) },
            text = { Text(claimResultDialogText!!) },
            confirmButton = {
                Button(onClick = { claimResultDialogText = null }, shape = PillShape) {
                    Text("Понятно")
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
        )
    }

    bgCollageDialogTargetWorks?.let { targetWorks ->
        CdzBgCollageJsonDialog(
            title = "Коллажи + JSON (подарки · 100%)",
            itemsCount = cachedGiftsBgItems?.size ?: targetWorks.size,
            isGiftsPack = true,
            isPreparingItems = isPreparingGiftsBgCollage,
            onStartExportCollages = {
                if (isPreparingGiftsBgCollage) return@CdzBgCollageJsonDialog
                scope.launch {
                    isPreparingGiftsBgCollage = true
                    try {
                        val bgItems = cachedGiftsBgItems?.takeIf { it.isNotEmpty() }
                            ?: resolveBgStarQuestItems(targetWorks).also { if (it.isNotEmpty()) cachedGiftsBgItems = it }
                        if (bgItems.isNotEmpty()) {
                            CdzBackgroundSolveService.startExportCollagesForItems(
                                context = context,
                                items = bgItems,
                            )
                            Toast.makeText(
                                context,
                                "Сбор коллажей 2×2 и промпта запущен в фоне (${bgItems.size}) — следите в статус-баре",
                                Toast.LENGTH_LONG,
                            ).show()
                        } else {
                            Toast.makeText(
                                context,
                                "Не найдено подходящих тестов МЭШ для фонового сбора",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    } catch (_: CancellationException) {
                        // ignore
                    } finally {
                        isPreparingGiftsBgCollage = false
                    }
                }
            },
            onSubmitAnswers = { rawAnswers ->
                if (isPreparingGiftsBgCollage) return@CdzBgCollageJsonDialog
                scope.launch {
                    isPreparingGiftsBgCollage = true
                    try {
                        val bgItems = cachedGiftsBgItems?.takeIf { it.isNotEmpty() }
                            ?: resolveBgStarQuestItems(targetWorks).also { if (it.isNotEmpty()) cachedGiftsBgItems = it }
                        if (bgItems.isNotEmpty()) {
                            CdzBackgroundSolveService.startSubmitPrefilledAnswers(
                                context = context,
                                items = bgItems,
                                rawAnswersText = rawAnswers,
                                isGiftsPack = true,
                            )
                            bgCollageDialogTargetWorks = null
                            Toast.makeText(
                                context,
                                "Сдача ответов запущена в фоне (${bgItems.size} · 100%) — итог в статус-баре",
                                Toast.LENGTH_LONG,
                            ).show()
                        } else {
                            Toast.makeText(
                                context,
                                "Не найдено подходящих тестов МЭШ для фоновой сдачи",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    } catch (_: CancellationException) {
                        // ignore
                    } finally {
                        isPreparingGiftsBgCollage = false
                    }
                }
            },
            onDismiss = { bgCollageDialogTargetWorks = null },
        )
    }

    if (showMultiAnswersDialog) {
        val previewSplits = remember(multiAnswersDraft, collectedQuestEntries) {
            CdzMultiQuestHelper.splitMultiTestAnswers(multiAnswersDraft, collectedQuestEntries)
        }
        AlertDialog(
            onDismissRequest = { showMultiAnswersDialog = false },
            icon = { Icon(Icons.Rounded.ContentPaste, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Ответы по тестам пакета", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Вставьте ответ нейросети (с заголовками `=== Тест 1 ===`, `=== Тест 2 ===` или нумерацией по порядку) — ответы распределятся по соответствующим тестам.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clipTxt = cm.primaryClip?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (clipTxt.isNotBlank()) multiAnswersDraft = clipTxt
                            else Toast.makeText(context, "Буфер обмена пуст", Toast.LENGTH_SHORT).show()
                        },
                        shape = PillShape
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Вставить из буфера")
                    }
                    OutlinedTextField(
                        value = multiAnswersDraft,
                        onValueChange = { multiAnswersDraft = it },
                        label = { Text("Ответы на тесты") },
                        minLines = 5,
                        maxLines = 9,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (collectedQuestEntries.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            collectedQuestEntries.forEachIndexed { idx, entry ->
                                val splitText = previewSplits[entry.workId].orEmpty()
                                val count = if (splitText.isBlank()) 0 else CdzAnswerParser.parseAnswers(splitText).size
                                Text(
                                    text = "Тест ${idx + 1} (${entry.title}): ${if (count > 0) "распознано $count отв." else "нет ответов"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (count > 0) scoreGreenColor else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val applied = viewModel.applySplitAnswersToQuestPack(multiAnswersDraft)
                                showMultiAnswersDialog = false
                                val msg = if (applied > 0) {
                                    "Ответы распределены по $applied тестам — нажмите «Вставить и сдать» на нужном тесте"
                                } else {
                                    "Не удалось сопоставить ответы с тестами"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            },
                            enabled = previewSplits.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                            shape = PillShape
                        ) {
                            Text("Только распределить по тестам")
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val applied = viewModel.applySplitAnswersToQuestPack(multiAnswersDraft)
                        showMultiAnswersDialog = false
                        if (applied > 0) {
                            val updatedEntries = viewModel.collectedQuestEntries.value
                            startMagicQuestBatch(updatedEntries)
                        } else {
                            Toast.makeText(context, "Не удалось сопоставить ответы с тестами", Toast.LENGTH_LONG).show()
                        }
                    },
                    enabled = previewSplits.isNotEmpty(),
                    shape = PillShape
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Вставить и сдать (${previewSplits.size})")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMultiAnswersDialog = false }, shape = PillShape) {
                    Text("Отмена")
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
        )
    }

    multiPackResult?.let { res ->
        AlertDialog(
            onDismissRequest = { multiPackResult = null },
            icon = { Icon(Icons.Rounded.DoneAll, contentDescription = null, tint = scoreGreenColor) },
            title = { Text("Пакет коллажей и промпт готов", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Единый промпт для всех выбранных тестов скопирован в буфер обмена.")
                    Text("Заданий всего: ${res.taskCount}", style = MaterialTheme.typography.bodySmall)
                    if (res.collageSavedCount > 0) {
                        Text(
                            "Коллажей (по 4 фото) в Галерее: ${res.collageSavedCount} -> Pictures/MeshExpressive",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (!res.originalsZipName.isNullOrBlank()) {
                        Text("ZIP-архив фото: Download/${res.originalsZipName}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (!res.txtFileName.isNullOrBlank()) {
                        Text("TXT с заданиями: Download/${res.txtFileName}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(onClick = { multiPackResult = null }, shape = PillShape) {
                    Text("Отлично")
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 1f)
        )
    }
}

@Composable
fun ShowcaseGiftCard(
    gift: RewardItem,
    onSendClick: () -> Unit
) {
    val context = LocalContext.current
    val animUrl = gift.animationUrl ?: gift.iconName

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSendClick() },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(92.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (!animUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(animUrl)
                            .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
                            .diskCachePolicy(coil.request.CachePolicy.ENABLED)
                            .crossfade(false)
                            .build(),
                        contentDescription = gift.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(80.dp)
                            .padding(4.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CardGiftcard,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = gift.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "${gift.costStars}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = StarGold
                )
                Spacer(modifier = Modifier.width(3.dp))
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = StarGold,
                    modifier = Modifier.size(15.dp)
                )
            }

            if (gift.remainingStock != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${gift.remainingStock} шт.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = onSendClick,
                shape = PillShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            ) {
                Text("Подарить", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}
