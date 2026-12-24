package ru.mesh.expressive.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import ru.mesh.expressive.data.local.CookieJarStore
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.remote.MeshNetworkClient
import ru.mesh.expressive.data.remote.MoskvenokApi
import ru.mesh.expressive.data.remote.MoskvenokDocumentResponse
import ru.mesh.expressive.data.remote.MoskvenokObjectsResponse
import ru.mesh.expressive.data.remote.MoskvenokSessionRefreshRequest
import ru.mesh.expressive.data.remote.MoskvenokSettings
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit

data class MoskvenokSnapshot(
    val enabled: Boolean = false,
    val processing: Boolean = false,
    val docName: String = "Москвёнок",
    val fields: List<Pair<String, String>> = emptyList(),
    val barcodePayload: String? = null,
    val validTimeMs: Long = 0L,
    val fetchedAtMs: Long = System.currentTimeMillis(),
    val isOfflineFallback: Boolean = false
)

data class MoskvenokUiState(
    val snapshot: MoskvenokSnapshot = MoskvenokSnapshot(),
    val isLoading: Boolean = false,
    val isEnabling: Boolean = false,
    val isRefreshingQr: Boolean = false,
    val error: String? = null
)

class MoskvenokException(
    message: String,
    val requiresRelogin: Boolean = false
) : Exception(message)

/**
 * Загрузка карты «Москвёнок» и включение сервиса без потери остальных
 * подключённых документов.
 *
 * Включение в официальном приложении — это не POST только с id Москвёнка:
 * сначала читается полный список `profile`/`favorites`, затем в него
 * добавляется нужный документ и настройки сохраняются целиком.
 */
class MoskvenokRepository(
    context: Context,
    private val sessionManager: SessionManager
) {

    private val appContext = context.applicationContext
    private val gson = Gson()

    /**
     * «Просачивание» при плохой связи: короткие таймауты, повтор при обрыве соединения и
     * никакой привязки к NET_CAPABILITY_VALIDATED — Android в школе часто считает сеть
     * «невалидированной», хотя mos.ru отвечает.
     */
    private val squeezeClient: OkHttpClient by lazy {
        MeshNetworkClient.noRedirectOkHttpClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val squeezeApi by lazy { MoskvenokApi.service(squeezeClient) }

    private fun apiFor(squeeze: Boolean) = if (squeeze) squeezeApi else defaultApi

    private fun maxProcessingWaitMsFor(squeeze: Boolean): Long =
        if (squeeze) SQUEEZE_MAX_PROCESSING_WAIT_MS else MAX_PROCESSING_WAIT_MS

    private val defaultApi by lazy {
        MoskvenokApi.service(MeshNetworkClient.noRedirectOkHttpClient)
    }

    /**
     * Сессия, для которой уже выполнен POST /settings/refresh.
     *
     * Официальное приложение делает этот запрос при каждом старте. Повторять
     * его на каждый polling-запрос не нужно, но после смены сессии — обязательно.
     */
    @Volatile
    private var activatedSession: String? = null

    private val deviceId: String by lazy {
        runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.uppercase()
            ?: "unknown"
    }

    private data class ApiResult<T>(val code: Int, val body: T?)

    private data class CachedMoskvenokFieldDto(
        @SerializedName("k") val label: String = "",
        @SerializedName("v") val value: String = ""
    )

    private data class CachedMoskvenokSnapshotDto(
        @SerializedName("enabled") val enabled: Boolean = false,
        @SerializedName("docName") val docName: String = "Москвёнок",
        @SerializedName("fields") val fields: List<CachedMoskvenokFieldDto> = emptyList(),
        @SerializedName("barcodePayload") val barcodePayload: String? = null,
        @SerializedName("validTimeMs") val validTimeMs: Long = 0L,
        @SerializedName("fetchedAtMs") val fetchedAtMs: Long = 0L
    )

    fun getCachedSnapshot(): MoskvenokSnapshot? = peekCachedSnapshot(appContext)

    fun clearCache() {
        inMemoryCachedSnapshot = null
        _cachedSnapshotFlow.value = null
        runCatching {
            appContext.getSharedPreferences(CACHE_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_CACHED_SNAPSHOT_JSON)
                .apply()
        }
    }

    private fun saveCachedSnapshot(snapshot: MoskvenokSnapshot) {
        val payload = snapshot.barcodePayload?.takeIf { it.isNotBlank() } ?: return
        if (!snapshot.enabled) return
        val clean = snapshot.copy(isOfflineFallback = false)
        inMemoryCachedSnapshot = clean
        _cachedSnapshotFlow.value = clean
        val dto = CachedMoskvenokSnapshotDto(
            enabled = true,
            docName = clean.docName,
            fields = clean.fields.map { CachedMoskvenokFieldDto(it.first, it.second) },
            barcodePayload = payload,
            validTimeMs = clean.validTimeMs,
            fetchedAtMs = clean.fetchedAtMs
        )
        runCatching {
            appContext.getSharedPreferences(CACHE_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CACHED_SNAPSHOT_JSON, gson.toJson(dto))
                .apply()
        }
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val active = cm.activeNetwork ?: return@runCatching false
                val caps = cm.getNetworkCapabilities(active) ?: return@runCatching false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    // NET_CAPABILITY_VALIDATED намеренно не требуется (школьный Wi-Fi / моб. сеть без валидации)
            } else {
                @Suppress("DEPRECATION")
                cm.activeNetworkInfo?.isConnected == true
            }
        }.getOrDefault(true)
    }

    private fun shouldUseOfflineFallback(error: Throwable): Boolean {
        if (!isNetworkAvailable()) return true
        if (error is IOException || error.cause is IOException) return true
        if (error is MoskvenokException && error.requiresRelogin) {
            // If cookies exist and we failed only because of network/timeout, keep cached QR;
            // if online and server explicitly rejected session (401/403), allow relogin error.
            return false
        }
        return true
    }

    suspend fun load(forceRefresh: Boolean = false): MoskvenokSnapshot =
        loadInternal(forceRefresh = forceRefresh, squeeze = false)

    private suspend fun loadInternal(
        forceRefresh: Boolean,
        squeeze: Boolean,
    ): MoskvenokSnapshot = withContext(Dispatchers.IO) {
        val cached = getCachedSnapshot()
        try {
            val fresh = withSessionRetry(squeeze) { session ->
                val objectsResult = fetchObjectsUntilReady(session, forceRefresh, squeeze)
                if (objectsResult.isProcessing()) {
                    return@withSessionRetry MoskvenokSnapshot(processing = true)
                }

                val objects = objectsResult.body
                    ?: throw MoskvenokException("Сервер не вернул список сервисов.")
                if (!MoskvenokApi.isEnabled(objects)) {
                    return@withSessionRetry MoskvenokSnapshot(enabled = false)
                }

                val docId = MoskvenokApi.meshDocId(
                    response = objects,
                    studentUuid = sessionManager.cachedProfile?.contingentGuid
                ) ?: return@withSessionRetry MoskvenokSnapshot(enabled = true)

                val documentResult = fetchDocumentUntilReady(session, docId, forceRefresh, squeeze)
                val document = documentResult.body
                if (documentResult.isProcessing()) {
                    return@withSessionRetry MoskvenokSnapshot(enabled = true, processing = true)
                }
                if (document == null) {
                    throw MoskvenokException("Сервер не вернул документ «Москвёнок».")
                }
                snapshotFrom(document)
            }

            if (fresh.enabled && !fresh.barcodePayload.isNullOrBlank()) {
                saveCachedSnapshot(fresh)
                return@withContext fresh.copy(isOfflineFallback = false)
            }
            if (fresh.processing && cached != null && !cached.barcodePayload.isNullOrBlank()) {
                return@withContext cached.copy(isOfflineFallback = true)
            }
            fresh
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            if (cached != null && !cached.barcodePayload.isNullOrBlank() && shouldUseOfflineFallback(error)) {
                return@withContext cached.copy(isOfflineFallback = true)
            }
            throw error
        }
    }

    /**
     * Одна попытка «просачивания»: быстрый клиент (connect 8s / read 12s / write 10s,
     * retryOnConnectionFailure) без проверки NET_CAPABILITY_VALIDATED. При успехе свежий
     * снимок сохраняется в кэш ([load] вызывает saveCachedSnapshot). При сетевой ошибке
     * возвращает кэш с `isOfflineFallback = true` (или бросает исключение, если кэша нет).
     */
    suspend fun loadSqueezeThrough(): MoskvenokSnapshot =
        loadInternal(forceRefresh = true, squeeze = true)

    suspend fun enable(): MoskvenokSnapshot = withContext(Dispatchers.IO) {
        withSessionRetry(squeeze = false) { session ->
            val current = fetchSettings(session, squeeze = false)
            if (!MoskvenokApi.canMergeSettings(current)) {
                throw MoskvenokException(
                    "Сервер вернул пустые настройки сервисов. " +
                        "Включение отменено, чтобы не отключить остальные сервисы."
                )
            }
            val merged = MoskvenokApi.withDocEnabled(current)
            saveSettings(session, merged, squeeze = false)
        }

        for (index in 0 until ENABLE_POLL_ATTEMPTS) {
            if (index > 0) delay(ENABLE_POLL_DELAY_MS)
            val snapshot = load(forceRefresh = index == 0)
            if (snapshot.enabled || snapshot.processing) return@withContext snapshot
        }
        val last = load(forceRefresh = true)
        if (last.enabled) last else MoskvenokSnapshot(enabled = true, processing = true)
    }

    private fun snapshotFrom(document: MoskvenokDocumentResponse): MoskvenokSnapshot =
        MoskvenokSnapshot(
            enabled = true,
            docName = document.docName?.trim().orEmpty().ifBlank { "Москвёнок" },
            fields = MoskvenokApi.currentFields(document),
            barcodePayload = MoskvenokApi.barcodePayload(document),
            validTimeMs = MoskvenokApi.validTimeMs(document),
            fetchedAtMs = System.currentTimeMillis()
        )

    /**
     * Повторяет запрос, пока сервер отвечает HTTP 202 / `refresh > 0`.
     *
     * В официальном приложении `refresh` — это пауза в секундах перед следующей
     * попыткой, а не число попыток. Ждём до [MAX_PROCESSING_WAIT_MS], после чего
     * отдаём `processing = true`: UI покажет экран обработки с ручным обновлением.
     */
    private suspend fun fetchObjectsUntilReady(
        session: String,
        forceRefresh: Boolean,
        squeeze: Boolean,
    ): ApiResult<MoskvenokObjectsResponse> {
        val maxWait = maxProcessingWaitMsFor(squeeze)
        var result = fetchObjects(session, forceRefresh, squeeze)
        var waited = 0L
        while (result.isProcessing() && waited < maxWait) {
            val pause = pauseFor(result.body?.refresh, waited, maxWait)
            delay(pause)
            waited += pause
            result = fetchObjects(session, forceRefresh = false, squeeze = squeeze)
        }
        return result
    }

    private suspend fun fetchDocumentUntilReady(
        session: String,
        docId: String,
        forceRefresh: Boolean,
        squeeze: Boolean,
    ): ApiResult<MoskvenokDocumentResponse> {
        val maxWait = maxProcessingWaitMsFor(squeeze)
        var result = fetchDocument(session, docId, forceRefresh, squeeze)
        var waited = 0L
        var emptyAttempts = 0
        while (waited < maxWait) {
            val processing = result.isProcessing()
            if (!processing && MoskvenokApi.barcodePayload(result.body) != null) break
            if (!processing) {
                emptyAttempts++
                if (emptyAttempts > EMPTY_DOCUMENT_POLL_ATTEMPTS) break
            }
            val pause = pauseFor(result.body?.refresh, waited, maxWait)
            delay(pause)
            waited += pause
            result = fetchDocument(session, docId, forceRefresh = false, squeeze = squeeze)
        }
        return result
    }

    private fun pauseFor(refresh: Int?, waitedMs: Long, maxWaitMs: Long): Long =
        MoskvenokApi.refreshDelayMs(refresh)
            .coerceAtMost(maxWaitMs - waitedMs)
            .coerceAtLeast(1L)

    private suspend fun <T> withSessionRetry(squeeze: Boolean, block: suspend (String) -> T): T {
        val firstSession = ensureSession(forceNew = false, squeeze = squeeze)
        return try {
            ensureSessionActivated(firstSession, squeeze)
            block(firstSession)
        } catch (error: MoskvenokException) {
            if (!error.requiresRelogin) throw error
            sessionManager.mosIdSession = null
            activatedSession = null
            val newSession = ensureSession(forceNew = true, squeeze = squeeze)
            ensureSessionActivated(newSession, squeeze)
            block(newSession)
        }
    }

    /**
     * Повторяет шаг первого входа официального My ID: POST /settings/refresh.
     *
     * Для нового устройства сервер до этого запроса отвечает на /objects
     * HTTP 202 с `refresh`, поэтому «Москвёнок» бесконечно показывает обработку.
     * После refresh документы становятся доступны без установки My ID.
     */
    private suspend fun ensureSessionActivated(session: String, squeeze: Boolean) {
        if (activatedSession == session) return
        val response = apiFor(squeeze).refreshSession(
            MoskvenokApi.headers(session, deviceId),
            MoskvenokSessionRefreshRequest()
        )
        ensureAuthorized(response.code())
        if (response.code() !in 200..399) {
            throw MoskvenokException(
                "Не удалось подготовить сервисы id.mos.ru (HTTP ${response.code()})."
            )
        }
        activatedSession = session
    }

    private suspend fun ensureSession(forceNew: Boolean = false, squeeze: Boolean = false): String {
        if (!forceNew) {
            sessionManager.mosIdSession
                ?.takeIf { it.isNotBlank() }
                ?.let { return it }
        }

        val jar = CookieJarStore.collect(appContext, sessionManager)
        if (jar.isEmpty()) {
            throw MoskvenokException(
                "Нет cookie-сессии МЭШ. Войдите через QR или вставьте cookie.",
                requiresRelogin = true
            )
        }

        val result = MoskvenokApi.obtainSession(
            jar = jar,
            device = deviceId,
            client = if (squeeze) squeezeClient else MeshNetworkClient.noRedirectOkHttpClient
        ) ?: throw MoskvenokException(
            "Не удалось получить сессию id.mos.ru. Войдите заново.",
            requiresRelogin = true
        )

        sessionManager.mosIdSession = result.sessionId
        if (result.cookies.isNotEmpty()) {
            sessionManager.authCookies = gson.toJson(result.cookies)
        }
        return result.sessionId
    }

    private suspend fun fetchObjects(
        session: String,
        forceRefresh: Boolean,
        squeeze: Boolean,
    ): ApiResult<MoskvenokObjectsResponse> {
        val response = apiFor(squeeze).objects(MoskvenokApi.headers(session, deviceId, forceRefresh))
        ensureAuthorized(response.code())
        if (!response.isSuccessful) {
            throw MoskvenokException("Не удалось загрузить сервисы (HTTP ${response.code()}).")
        }
        return ApiResult(response.code(), response.body())
    }

    private suspend fun fetchDocument(
        session: String,
        docId: String,
        forceRefresh: Boolean,
        squeeze: Boolean,
    ): ApiResult<MoskvenokDocumentResponse> {
        val response = apiFor(squeeze).document(
            url = MoskvenokApi.documentUrl(docId),
            headers = MoskvenokApi.headers(session, deviceId, forceRefresh)
        )
        ensureAuthorized(response.code())
        if (!response.isSuccessful) {
            throw MoskvenokException("Не удалось загрузить документ (HTTP ${response.code()}).")
        }
        return ApiResult(response.code(), response.body())
    }

    private suspend fun fetchSettings(session: String, squeeze: Boolean): MoskvenokSettings {
        val response = apiFor(squeeze).settings(MoskvenokApi.headers(session, deviceId))
        ensureAuthorized(response.code())
        if (!response.isSuccessful) {
            throw MoskvenokException("Не удалось получить настройки сервисов (HTTP ${response.code()}).")
        }
        return response.body()
            ?: throw MoskvenokException("Сервер не вернул настройки сервисов.")
    }

    private suspend fun saveSettings(session: String, settings: MoskvenokSettings, squeeze: Boolean) {
        val response = apiFor(squeeze).saveSettings(MoskvenokApi.headers(session, deviceId), settings)
        ensureAuthorized(response.code())
        // 3xx для settings/docs официальное приложение тоже считает успехом.
        if (response.code() !in 200..399) {
            throw MoskvenokException("Не удалось сохранить настройки сервисов (HTTP ${response.code()}).")
        }
    }

    private fun ensureAuthorized(code: Int) {
        if (code == 401 || code == 403) {
            throw MoskvenokException("Сессия id.mos.ru истекла.", requiresRelogin = true)
        }
    }

    private fun ApiResult<*>.isProcessing(): Boolean =
        code == 202 || MoskvenokApi.isProcessing(body as? MoskvenokObjectsResponse) ||
            MoskvenokApi.isProcessing(body as? MoskvenokDocumentResponse)

    companion object {
        private const val CACHE_PREFS_NAME = "moskvenok_qr_cache_v1"
        private const val KEY_CACHED_SNAPSHOT_JSON = "last_snapshot_json"
        private val sharedGson = Gson()

        @Volatile
        private var inMemoryCachedSnapshot: MoskvenokSnapshot? = null

        private val _cachedSnapshotFlow = MutableStateFlow<MoskvenokSnapshot?>(null)
        val cachedSnapshotFlow: StateFlow<MoskvenokSnapshot?> = _cachedSnapshotFlow.asStateFlow()

        /**
         * Lightweight cache peek usable from Widgets, QS Tile, Workers and UI without instantiating a full repository.
         */
        fun peekCachedSnapshot(context: Context?): MoskvenokSnapshot? {
            inMemoryCachedSnapshot?.takeIf { it.enabled && !it.barcodePayload.isNullOrBlank() }?.let {
                if (_cachedSnapshotFlow.value == null) _cachedSnapshotFlow.value = it
                return it
            }
            val appCtx = context?.applicationContext ?: return null
            val raw = runCatching {
                appCtx.getSharedPreferences(CACHE_PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_CACHED_SNAPSHOT_JSON, null)
            }.getOrNull() ?: return null
            val dto = runCatching { sharedGson.fromJson(raw, CachedMoskvenokSnapshotDto::class.java) }.getOrNull()
                ?: return null
            val payload = dto.barcodePayload?.takeIf { it.isNotBlank() } ?: return null
            val restored = MoskvenokSnapshot(
                enabled = dto.enabled,
                processing = false,
                docName = dto.docName.ifBlank { "Москвёнок" },
                fields = dto.fields.orEmpty().map { (it.label ?: "") to (it.value ?: "") },
                barcodePayload = payload,
                validTimeMs = dto.validTimeMs,
                fetchedAtMs = dto.fetchedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                isOfflineFallback = false
            )
            if (restored.enabled) {
                inMemoryCachedSnapshot = restored
                _cachedSnapshotFlow.value = restored
            }
            return restored
        }

        /** Forces reloading the disk snapshot into [cachedSnapshotFlow] (e.g. after a worker update). */
        fun hydrateFlowFromDisk(context: Context?): MoskvenokSnapshot? {
            val appCtx = context?.applicationContext ?: return inMemoryCachedSnapshot
            val raw = runCatching {
                appCtx.getSharedPreferences(CACHE_PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_CACHED_SNAPSHOT_JSON, null)
            }.getOrNull() ?: return inMemoryCachedSnapshot
            val dto = runCatching { sharedGson.fromJson(raw, CachedMoskvenokSnapshotDto::class.java) }.getOrNull()
                ?: return inMemoryCachedSnapshot
            val payload = dto.barcodePayload?.takeIf { it.isNotBlank() } ?: return inMemoryCachedSnapshot
            val restored = MoskvenokSnapshot(
                enabled = dto.enabled,
                processing = false,
                docName = dto.docName.ifBlank { "Москвёнок" },
                fields = dto.fields.orEmpty().map { (it.label ?: "") to (it.value ?: "") },
                barcodePayload = payload,
                validTimeMs = dto.validTimeMs,
                fetchedAtMs = dto.fetchedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                isOfflineFallback = false
            )
            if (restored.enabled) {
                val current = inMemoryCachedSnapshot
                if (current == null || restored.fetchedAtMs >= current.fetchedAtMs) {
                    inMemoryCachedSnapshot = restored
                    _cachedSnapshotFlow.value = restored
                }
            }
            return inMemoryCachedSnapshot
        }

        /**
         * Pure JVM-testable helper: merges the ViewModel's snapshot with the latest background-cached
         * snapshot so UI immediately displays QR refreshed by [ru.mesh.expressive.worker.MoskvenokQrSqueezeWorker].
         */
        fun pickFresherSnapshot(
            primary: MoskvenokSnapshot,
            cached: MoskvenokSnapshot?,
        ): MoskvenokSnapshot {
            if (cached == null || !cached.enabled || cached.barcodePayload.isNullOrBlank()) {
                return primary
            }
            if (primary.barcodePayload.isNullOrBlank()) {
                return cached
            }
            if (!cached.isOfflineFallback && (primary.isOfflineFallback || cached.fetchedAtMs > primary.fetchedAtMs)) {
                return cached
            }
            return primary
        }

        /**
         * Сколько максимум ждём, пока сервер закончит обработку документов.
         * После этого отдаём processing = true и даём пользователю обновить вручную.
         */
        private const val MAX_PROCESSING_WAIT_MS = 90_000L
        private const val SQUEEZE_MAX_PROCESSING_WAIT_MS = 20_000L
        private const val EMPTY_DOCUMENT_POLL_ATTEMPTS = 4
        private const val ENABLE_POLL_ATTEMPTS = 5
        private const val ENABLE_POLL_DELAY_MS = 3_000L
    }
}
