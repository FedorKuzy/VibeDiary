package ru.mesh.expressive.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.model.LeagueMemberDto
import ru.mesh.expressive.data.model.LeagueMembersRequest
import ru.mesh.expressive.data.model.TournamentParticipantUiItem
import ru.mesh.expressive.data.model.TournamentTaskUiItem
import ru.mesh.expressive.data.model.TournamentUiItem
import ru.mesh.expressive.data.model.TournamentsFiltersRequest
import ru.mesh.expressive.data.model.TournamentsPaginationRequest
import ru.mesh.expressive.data.model.TournamentsSearchRequest
import ru.mesh.expressive.data.model.toParticipantUiItems
import ru.mesh.expressive.data.model.toUiModel
import ru.mesh.expressive.data.remote.MeshNetworkClient
import ru.mesh.expressive.data.remote.RegionRegistry
import ru.mesh.expressive.data.remote.TournamentsApi
import ru.mesh.expressive.data.remote.TournamentsNetworkProvider

data class TournamentDetailPayload(
    val tournament: TournamentUiItem,
    val participants: List<TournamentParticipantUiItem>,
    val leaderboardError: String? = null,
    val fromOfflineCache: Boolean = false,
    val cachedAtMs: Long? = null,
)

private data class CachedTournamentsListPayload(
    val items: List<TournamentUiItem> = emptyList(),
    val updatedAtMs: Long = 0L,
)

private data class CachedTournamentDetailPayload(
    val tournament: TournamentUiItem? = null,
    val participants: List<TournamentParticipantUiItem> = emptyList(),
    val updatedAtMs: Long = 0L,
)

class TournamentsRepository(
    private val sessionManager: SessionManager,
    private val api: TournamentsApi = TournamentsNetworkProvider.api
) {
    companion object {
        private const val OFFLINE_CACHE_PREFS = "tournaments_offline_cache_v1"
        private const val KEY_LIST_PREFIX = "tournaments_list_"
        private const val KEY_DETAIL_PREFIX = "tournament_detail_"
    }

    private val gson = Gson()

    @Volatile
    var lastListFromOfflineCache: Boolean = false
        private set

    @Volatile
    var lastListCacheNote: String? = null
        private set

    private fun cachePrefs(): SharedPreferences? = runCatching {
        sessionManager.appContext.getSharedPreferences(OFFLINE_CACHE_PREFS, Context.MODE_PRIVATE)
    }.getOrNull()

    private fun cacheScope(): String {
        val pid = runCatching { sessionManager.profileId }.getOrNull().orEmpty().trim()
        if (pid.isNotBlank()) return pid
        val person = runCatching { sessionManager.personId }.getOrDefault(0L)
        return if (person > 0L) person.toString() else "default"
    }

    private fun listCacheKey(): String = "$KEY_LIST_PREFIX${cacheScope()}"
    private fun detailCacheKey(workId: String): String = "$KEY_DETAIL_PREFIX${cacheScope()}_$workId"

    fun getCachedTournaments(): List<TournamentUiItem> {
        val raw = cachePrefs()?.getString(listCacheKey(), null) ?: return emptyList()
        return runCatching {
            gson.fromJson(raw, CachedTournamentsListPayload::class.java)?.items.orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun saveCachedTournaments(items: List<TournamentUiItem>) {
        // Никогда не затираем хороший кэш пустым списком.
        if (items.isEmpty()) return
        val payload = CachedTournamentsListPayload(
            items = items,
            updatedAtMs = System.currentTimeMillis(),
        )
        runCatching {
            cachePrefs()?.edit()?.putString(listCacheKey(), gson.toJson(payload))?.apply()
        }
    }

    fun getCachedTournamentDetail(workId: String): TournamentDetailPayload? {
        if (workId.isBlank()) return null
        val raw = cachePrefs()?.getString(detailCacheKey(workId), null) ?: return null
        val parsed = runCatching {
            gson.fromJson(raw, CachedTournamentDetailPayload::class.java)
        }.getOrNull() ?: return null
        val tournament = parsed.tournament ?: return null
        return TournamentDetailPayload(
            tournament = tournament,
            participants = parsed.participants.orEmpty(),
            leaderboardError = null,
            fromOfflineCache = true,
            cachedAtMs = parsed.updatedAtMs.takeIf { it > 0L },
        )
    }

    private fun saveCachedTournamentDetail(
        workId: String,
        tournament: TournamentUiItem,
        participants: List<TournamentParticipantUiItem>,
    ) {
        if (workId.isBlank()) return
        val existingParticipants = if (participants.isEmpty()) {
            getCachedTournamentDetail(workId)?.participants.orEmpty()
        } else {
            emptyList()
        }
        val effectiveParticipants = if (participants.isNotEmpty()) participants else existingParticipants
        val payload = CachedTournamentDetailPayload(
            tournament = tournament,
            participants = effectiveParticipants,
            updatedAtMs = System.currentTimeMillis(),
        )
        runCatching {
            cachePrefs()?.edit()?.putString(detailCacheKey(workId), gson.toJson(payload))?.apply()
        }
    }

    private fun authContext(): Triple<String, Long, Long?>? {
        val rawToken = sessionManager.authToken?.takeIf { it.isNotBlank() } ?: return null
        val bearer = if (rawToken.startsWith("Bearer ")) rawToken else "Bearer $rawToken"
        val profileId = sessionManager.profileId.toLongOrNull() ?: 0L
        if (profileId <= 0L) return null
        val cachedGamifId = sessionManager.cachedGamificationProfile?.id
        return Triple(bearer, profileId, cachedGamifId)
    }

    private suspend fun resolveGamificationProfileId(
        bearer: String,
        profileId: Long,
        cachedGamifId: Long?
    ): Long {
        if (cachedGamifId != null && cachedGamifId > 0L) return cachedGamifId
        val personId = sessionManager.cachedProfile?.personId ?: sessionManager.personId
        if (personId > 0L) {
            val resp = runCatching {
                MeshNetworkClient.gamificationApi.getGamificationProfile(
                    token = bearer,
                    profileId = profileId,
                    personId = personId.toString()
                )
            }.getOrNull()
            val fetchedId = resp?.body()?.id
            if (fetchedId != null && fetchedId > 0L) {
                resp.body()?.let { sessionManager.cachedGamificationProfile = it }
                return fetchedId
            }
        }
        return profileId
    }

    suspend fun loadTournaments(
        classLevelId: Int,
        isFemale: Boolean
    ): Result<List<TournamentUiItem>> = withContext(Dispatchers.IO) {
        val cached = getCachedTournaments()
        val auth = authContext()
        if (auth == null) {
            if (cached.isNotEmpty()) {
                lastListFromOfflineCache = true
                lastListCacheNote = "Показан офлайн-кэш турниров"
                return@withContext Result.success(cached)
            }
            lastListFromOfflineCache = false
            lastListCacheNote = null
            return@withContext Result.failure(IllegalStateException("Требуется авторизация"))
        }
        val (bearer, profileId, cachedGamifId) = auth
        try {
            val gamifId = resolveGamificationProfileId(bearer, profileId, cachedGamifId)
            val parallelIds = classLevelId.takeIf { it > 0 }?.let { listOf(it) }
            val resp = api.searchTournaments(
                token = bearer,
                profileId = profileId,
                gamificationProfileId = gamifId.toString(),
                request = TournamentsSearchRequest(
                    pagination = TournamentsPaginationRequest(pageNumber = 1, pageSize = 50),
                    filters = TournamentsFiltersRequest(
                        workTypeIds = listOf(TournamentsFiltersRequest.WORK_TYPE_TOURNAMENTS),
                        parallelIds = parallelIds
                    )
                )
            )
            if (!resp.isSuccessful) {
                val errMsg = "Не удалось загрузить турниры (HTTP ${resp.code()})"
                if (cached.isNotEmpty()) {
                    lastListFromOfflineCache = true
                    lastListCacheNote = "Офлайн-кэш · $errMsg"
                    return@withContext Result.success(cached)
                }
                lastListFromOfflineCache = false
                lastListCacheNote = null
                return@withContext Result.failure(IllegalStateException(errMsg))
            }
            val items = resp.body()?.resolvedItems.orEmpty().map { dto ->
                dto.toUiModel(currentUserPlace = null, isFemale = isFemale)
            }
            if (items.isNotEmpty()) {
                saveCachedTournaments(items)
            }
            lastListFromOfflineCache = false
            lastListCacheNote = null
            Result.success(items)
        } catch (e: Exception) {
            if (cached.isNotEmpty()) {
                lastListFromOfflineCache = true
                lastListCacheNote = "Офлайн-кэш · нет подключения к серверу"
                return@withContext Result.success(cached)
            }
            lastListFromOfflineCache = false
            lastListCacheNote = null
            Result.failure(e)
        }
    }

    private data class LeaderboardFetchResult(
        val participants: List<TournamentParticipantUiItem>,
        val error: String?,
    )

    private suspend fun fetchLeaderboardWithFallbacks(
        bearer: String,
        profileId: Long,
        gamifId: Long,
        workId: String,
    ): LeaderboardFetchResult {
        val profileCandidates = buildList {
            add(gamifId.toString())
            val pidStr = profileId.toString()
            if (profileId > 0L && pidStr != gamifId.toString()) {
                add(pidStr)
            }
        }
        val pageCandidates = listOf(1, 0)

        var anySuccessful = false
        var lastError: String? = null
        var bestMembers: List<LeagueMemberDto> = emptyList()

        outer@ for (pathProfileId in profileCandidates) {
            for (pageNumber in pageCandidates) {
                val attempt = runCatching {
                    api.getTournamentParticipants(
                        token = bearer,
                        profileId = profileId,
                        gamificationProfileId = pathProfileId,
                        workId = workId,
                        request = LeagueMembersRequest(
                            pagination = TournamentsPaginationRequest(
                                pageNumber = pageNumber,
                                pageSize = 100,
                            )
                        )
                    )
                }
                val resp = attempt.getOrNull()
                if (resp == null) {
                    val ex = attempt.exceptionOrNull()
                    lastError = ex?.message?.takeIf { it.isNotBlank() } ?: "Ошибка сети при загрузке рейтинга"
                    continue
                }
                if (resp.isSuccessful) {
                    anySuccessful = true
                    val members = resp.body()?.resolvedMembers.orEmpty()
                    if (members.isNotEmpty()) {
                        bestMembers = members
                        break@outer
                    }
                } else {
                    lastError = "Не удалось загрузить рейтинг (HTTP ${resp.code()})"
                }
            }
        }

        if (bestMembers.isNotEmpty()) {
            val mapped = bestMembers.toParticipantUiItems(gamifId).map { participant ->
                if (!participant.isCurrentUser && participant.profileId == profileId) {
                    participant.copy(isCurrentUser = true)
                } else {
                    participant
                }
            }
            return LeaderboardFetchResult(participants = mapped, error = null)
        }

        return if (anySuccessful) {
            LeaderboardFetchResult(participants = emptyList(), error = null)
        } else {
            LeaderboardFetchResult(
                participants = emptyList(),
                error = lastError ?: "Не удалось загрузить таблицу лидеров",
            )
        }
    }

    suspend fun loadTournamentDetail(
        workId: String,
        isFemale: Boolean
    ): Result<TournamentDetailPayload> = withContext(Dispatchers.IO) {
        val cachedDetail = getCachedTournamentDetail(workId)
        val auth = authContext()
        if (auth == null) {
            if (cachedDetail != null) {
                return@withContext Result.success(cachedDetail.copy(fromOfflineCache = true))
            }
            return@withContext Result.failure(IllegalStateException("Требуется авторизация"))
        }
        val (bearer, profileId, cachedGamifId) = auth
        try {
            val gamifId = resolveGamificationProfileId(bearer, profileId, cachedGamifId)
            val detailResp = api.getTournamentDetails(
                token = bearer,
                profileId = profileId,
                gamificationProfileId = gamifId.toString(),
                workId = workId
            )
            if (!detailResp.isSuccessful) {
                if (cachedDetail != null) {
                    return@withContext Result.success(
                        cachedDetail.copy(
                            fromOfflineCache = true,
                            leaderboardError = cachedDetail.leaderboardError,
                        )
                    )
                }
                return@withContext Result.failure(
                    IllegalStateException("Не удалось загрузить турнир (HTTP ${detailResp.code()})")
                )
            }
            val dto = detailResp.body()
                ?: return@withContext if (cachedDetail != null) {
                    Result.success(cachedDetail.copy(fromOfflineCache = true))
                } else {
                    Result.failure(IllegalStateException("Пустой ответ сервера"))
                }

            val preliminary = dto.toUiModel(currentUserPlace = null, isFemale = isFemale)
            val isFinished = preliminary.isCompleted || preliminary.hasEndedByStatus || preliminary.hasEndedByDate
            val shouldFetchParticipants = preliminary.hasSignedUp || preliminary.hasStarted || isFinished

            val fetchedLeaderboard = if (shouldFetchParticipants) {
                fetchLeaderboardWithFallbacks(
                    bearer = bearer,
                    profileId = profileId,
                    gamifId = gamifId,
                    workId = workId,
                )
            } else {
                LeaderboardFetchResult(participants = emptyList(), error = null)
            }

            val effectiveParticipants = if (fetchedLeaderboard.participants.isNotEmpty()) {
                fetchedLeaderboard.participants
            } else if (fetchedLeaderboard.error != null && cachedDetail != null && cachedDetail.participants.isNotEmpty()) {
                cachedDetail.participants
            } else {
                fetchedLeaderboard.participants
            }

            val effectiveLeaderboardError = if (fetchedLeaderboard.error != null &&
                effectiveParticipants.isNotEmpty() &&
                fetchedLeaderboard.participants.isEmpty()
            ) {
                "Показан сохранённый рейтинг (${fetchedLeaderboard.error})"
            } else {
                fetchedLeaderboard.error
            }

            val myPlace = effectiveParticipants.firstOrNull { it.isCurrentUser }?.place
            val mappedTournament = dto.toUiModel(currentUserPlace = myPlace, isFemale = isFemale)

            saveCachedTournamentDetail(
                workId = workId,
                tournament = mappedTournament,
                participants = effectiveParticipants,
            )

            Result.success(
                TournamentDetailPayload(
                    tournament = mappedTournament,
                    participants = effectiveParticipants,
                    leaderboardError = effectiveLeaderboardError,
                    fromOfflineCache = false,
                    cachedAtMs = System.currentTimeMillis(),
                )
            )
        } catch (e: Exception) {
            if (cachedDetail != null) {
                return@withContext Result.success(cachedDetail.copy(fromOfflineCache = true))
            }
            Result.failure(e)
        }
    }

    suspend fun signUpTournament(workId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (bearer, profileId, cachedGamifId) = authContext()
            ?: return@withContext Result.failure(IllegalStateException("Требуется авторизация"))
        try {
            val gamifId = resolveGamificationProfileId(bearer, profileId, cachedGamifId)
            val resp = api.signUpTournament(
                token = bearer,
                profileId = profileId,
                gamificationProfileId = gamifId.toString(),
                workId = workId
            )
            if (resp.isSuccessful) {
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException("Не удалось принять участие в турнире (HTTP ${resp.code()})"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun claimTournamentPoints(workId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val (bearer, profileId, cachedGamifId) = authContext()
            ?: return@withContext Result.failure(IllegalStateException("Требуется авторизация"))
        try {
            val gamifId = resolveGamificationProfileId(bearer, profileId, cachedGamifId)
            val resp = api.claimTournamentPoints(
                token = bearer,
                profileId = profileId,
                gamificationProfileId = gamifId.toString(),
                workId = workId
            )
            if (resp.isSuccessful) {
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException("Не удалось начислить звёзды (HTTP ${resp.code()})"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun launchTournamentTask(
        task: TournamentTaskUiItem,
        tournamentId: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val materialId = task.materialId
            ?: return@withContext Result.failure(IllegalStateException("У задания отсутствует materialId"))
        val (bearer, _, _) = authContext()
            ?: return@withContext Result.failure(IllegalStateException("Требуется авторизация"))
        try {
            val region = RegionRegistry.currentRegion
            val baseSchoolUrl = region.apiSchoolUrl.trimEnd('/')
            val launchUrl = "$baseSchoolUrl/${region.ejApiPrefix}/partners/v1/homeworks/launch"
            val profileId = sessionManager.profileId
            val resp = MeshNetworkClient.partnerLaunchApi.launchPartnerHomework(
                url = launchUrl,
                token = bearer,
                profileId = profileId,
                subsystem = region.mesSubsystem,
                clientType = "diary-mobile",
                materialId = materialId,
                workId = task.workId ?: tournamentId
            )
            val code = resp.code()
            if (code in 300..399) {
                val resolvedLocation = resolveLaunchUrlCandidate(resp.headers()["Location"], baseSchoolUrl)
                if (!resolvedLocation.isNullOrBlank()) {
                    return@withContext Result.success(resolvedLocation)
                }
            }
            if (resp.isSuccessful || code in 300..399) {
                val rawBody = (resp.body() ?: resp.errorBody())?.string()?.trim().orEmpty()
                val jsonUrl = if (rawBody.startsWith("{")) {
                    runCatching {
                        val json = JSONObject(rawBody)
                        json.optString("url").ifBlank { json.optString("link") }
                    }.getOrNull()
                } else null
                val resolvedBodyUrl = resolveLaunchUrlCandidate(jsonUrl ?: rawBody, baseSchoolUrl)
                if (!resolvedBodyUrl.isNullOrBlank()) {
                    return@withContext Result.success(resolvedBodyUrl)
                }
            }
            Result.failure(IllegalStateException("Не удалось открыть задание (HTTP $code)"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun resolveLaunchUrlCandidate(candidate: String?, baseSchoolUrl: String): String? {
        val cleaned = candidate?.trim()?.removeSurrounding("\"")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return when {
            cleaned.startsWith("http://", ignoreCase = true) ||
                cleaned.startsWith("https://", ignoreCase = true) -> cleaned
            cleaned.startsWith("//") -> "https:$cleaned"
            cleaned.startsWith("/") -> "$baseSchoolUrl$cleaned"
            else -> null
        }
    }
}
