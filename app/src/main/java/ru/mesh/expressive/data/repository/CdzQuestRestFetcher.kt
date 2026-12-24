package ru.mesh.expressive.data.repository

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import ru.mesh.expressive.data.local.CdzCookieJar
import ru.mesh.expressive.data.local.CookieJarStore
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.model.WorkExecutionStatus
import ru.mesh.expressive.data.model.WorkItem
import ru.mesh.expressive.data.remote.MeshNetworkClient
import ru.mesh.expressive.data.remote.RegionRegistry
import ru.mesh.expressive.feature.cdz.CdzTask
import ru.mesh.expressive.feature.cdz.parseOptions
import ru.mesh.expressive.feature.cdz.parseTasks
import ru.mesh.expressive.util.CdzCollageAndPackageHelper
import ru.mesh.expressive.util.CdzMultiQuestHelper
import ru.mesh.expressive.util.QuestPackEntry
import ru.mesh.expressive.util.QuestPackImage
import ru.mesh.expressive.util.QuestTaskImageRef
import java.net.URI
import java.util.concurrent.TimeUnit

data class QuestRestFetchResult(
    val collectedEntries: List<QuestPackEntry>,
    val fallbackWebViewWorks: List<WorkItem>,
    val errors: List<String> = emptyList(),
    val requiresEomAuth: Boolean = false
)

/**
 * Background REST collector for "Задания за звёзды" (`WorkItem`).
 *
 * Uses [CdzSolveClient] and [CdzFizikonClient] directly in `Dispatchers.IO` without opening a heavy
 * WebView, strictly extracting tasks, options, and images without submitting answers or completing
 * attempts. Any unsupported or interactive WebView-only quests are returned in [QuestRestFetchResult.fallbackWebViewWorks].
 */
object CdzQuestRestFetcher {

    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    private const val MAX_IMAGES_PER_QUEST = 32

    private val imageHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private data class DownloadedQuestImages(
        val images: List<QuestPackImage>,
        val failedLinks: List<Pair<String, String>>
    )

    suspend fun fetch(
        context: Context,
        sessionManager: SessionManager,
        works: List<WorkItem>,
        launchWork: suspend (WorkItem) -> Result<String>,
        onProgress: suspend (String) -> Unit = {},
        onEntryCollected: suspend (QuestPackEntry) -> Unit = {}
    ): QuestRestFetchResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val targetWorks = works
            .filter { it.status == WorkExecutionStatus.INCOMPLETE }
            .distinctBy { it.id }

        if (targetWorks.isEmpty()) {
            return@withContext QuestRestFetchResult(
                collectedEntries = emptyList(),
                fallbackWebViewWorks = emptyList()
            )
        }

        val collectedEntries = mutableListOf<QuestPackEntry>()
        val fallbackWebViewWorks = mutableListOf<WorkItem>()
        val errors = mutableListOf<String>()
        var requiresEomAuth = false

        for ((index, work) in targetWorks.withIndex()) {
            val title = work.title.ifBlank { "Задание за звезды" }
            onProgress("Читаем через REST: ${index + 1}/${targetWorks.size} — $title")

            val launchResult = try {
                launchWork(work)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Result.failure(e)
            }

            val rawLaunchUrl = launchResult.getOrNull()?.trim().orEmpty()
            if (launchResult.isFailure || rawLaunchUrl.isBlank()) {
                val msg = launchResult.exceptionOrNull()?.message
                    ?.takeIf { it.isNotBlank() }
                    ?: "Не удалось получить ссылку на задание «$title»"
                errors += msg
                continue
            }

            val derivedPage = CdzSolveClient.derivePageUrl(rawLaunchUrl)
            var inspectionUrl = derivedPage ?: rawLaunchUrl

            if (CdzSolveClient.challengeOf(inspectionUrl) == null &&
                !CdzFizikonClient.isFizikonUrl(inspectionUrl) &&
                rawLaunchUrl.contains("/launcher/", ignoreCase = true)
            ) {
                peekLauncherRedirectTarget(sessionManager, rawLaunchUrl)?.let { redirected ->
                    inspectionUrl = redirected
                }
            }

            val isChallenge = CdzSolveClient.challengeOf(inspectionUrl) != null
            val isFizikon = CdzFizikonClient.isFizikonUrl(inspectionUrl)

            if (!isChallenge && !isFizikon) {
                fallbackWebViewWorks += work
                continue
            }

            try {
                val (tasks, resolvedTitle, refererUrl, cookieHeader) = if (isChallenge) {
                    val clientSourceUrl = if (CdzSolveClient.challengeOf(derivedPage ?: rawLaunchUrl) != null) {
                        rawLaunchUrl
                    } else {
                        inspectionUrl
                    }
                    val client = CdzSolveClient.create(appContext, sessionManager, clientSourceUrl)
                    client.ensureSession()
                    val challenge = CdzSolveClient.challengeOf(client.pageUrl)
                        ?: throw CdzSolveException("В ссылке запуска нет задания ЦДЗ.")
                    runCatching { client.challengeInfo(challenge) }
                    // Read-only collection: start/resume attempt strictly to inspect tasks;
                    // NEVER call sendAnswer or completeAttempt here.
                    val attemptJson = JSONObject(client.startAttempt(challenge).toString())
                    val parsed = parseTasks(attemptJson)
                    Quad(parsed, title, client.pageUrl, client.cookieHeader())
                } else {
                    val fizTarget = derivedPage ?: inspectionUrl
                    val fiz = CdzFizikonClient.open(appContext, sessionManager, fizTarget)
                    Quad(
                        fiz.tasks,
                        title.ifBlank { fiz.title }.ifBlank { "Облако знаний" },
                        fizTarget,
                        null
                    )
                }

                if (tasks.isEmpty() || isInteractiveWebViewOnly(tasks)) {
                    fallbackWebViewWorks += work
                    continue
                }

                val extraction = CdzMultiQuestHelper.collectTaskImages(tasks)
                val downloaded = downloadQuestImages(
                    context = appContext,
                    sessionManager = sessionManager,
                    workId = work.id,
                    imageRefs = extraction.images,
                    refererUrl = refererUrl,
                    clientCookieHeader = cookieHeader
                )

                val formattedText = CdzMultiQuestHelper.formatTasksForQuestPack(
                    title = resolvedTitle,
                    tasks = tasks,
                    imageTagsByTask = extraction.imageTagsByTask,
                    failedImageLinks = downloaded.failedLinks
                )

                val entry = QuestPackEntry(
                    workId = work.id,
                    title = resolvedTitle,
                    launchUrl = rawLaunchUrl,
                    taskCount = tasks.size,
                    formattedTasksText = formattedText,
                    images = downloaded.images
                )
                collectedEntries += entry
                onEntryCollected(entry)
            } catch (ce: CancellationException) {
                throw ce
            } catch (eom: CdzEomAuthRequiredException) {
                requiresEomAuth = true
                eom.message?.takeIf { it.isNotBlank() }?.let { errors += it }
                fallbackWebViewWorks += work
            } catch (err: Exception) {
                err.message?.takeIf { it.isNotBlank() }?.let { errors += "$title: $it" }
                fallbackWebViewWorks += work
            }
        }

        QuestRestFetchResult(
            collectedEntries = collectedEntries,
            fallbackWebViewWorks = fallbackWebViewWorks,
            errors = errors.distinct(),
            requiresEomAuth = requiresEomAuth
        )
    }

    private data class Quad(
        val tasks: List<CdzTask>,
        val title: String,
        val refererUrl: String,
        val cookieHeader: String?
    )

    private fun isInteractiveWebViewOnly(tasks: List<CdzTask>): Boolean {
        if (tasks.isEmpty()) return true
        val extraction = CdzMultiQuestHelper.collectTaskImages(tasks)
        return tasks.all { task ->
            val hasQuestionText = (0 until task.question.length()).any { idx ->
                val b = task.question.optJSONObject(idx) ?: return@any false
                b.optString("text").isNotBlank() ||
                    b.optString("content").isNotBlank() ||
                    (b.optJSONArray("content")?.length() ?: 0) > 0 ||
                    b.has("table")
            }
            val hasOptions = parseOptions(task.answer).isNotEmpty() ||
                (task.answer.optJSONArray("text_position")?.length() ?: 0) > 0 ||
                (task.answer.optJSONArray("cells")?.length() ?: 0) > 0 ||
                task.answer.has("table") ||
                (task.answer.optJSONArray("group_options")?.length() ?: 0) > 0
            val isTextOrNumInput = task.type in setOf(
                "answer/number",
                "answer/number/interval",
                "answer/string",
                "answer/string/multiple",
                "answer/free"
            )
            !hasQuestionText && !hasOptions && !isTextOrNumInput && extraction.images.isEmpty()
        }
    }

    private fun peekLauncherRedirectTarget(
        sessionManager: SessionManager,
        launcherUrl: String
    ): String? {
        val rawToken = sessionManager.authToken?.removePrefix("Bearer ")?.trim().orEmpty()
        if (rawToken.isBlank()) return null
        val region = RegionRegistry.currentRegion
        val pid = sessionManager.profileId.takeIf { it.isNotBlank() }
            ?: sessionManager.studentId.takeIf { it > 0L }?.toString()
            ?: ""
        return runCatching {
            val req = Request.Builder()
                .url(launcherUrl)
                .get()
                .addHeader("User-Agent", BROWSER_UA)
                .addHeader("Authorization", "Bearer $rawToken")
                .addHeader("Auth-Token", rawToken)
                .apply { if (pid.isNotBlank()) addHeader("Profile-Id", pid) }
                .addHeader("x-mes-subsystem", region.mesSubsystem)
                .addHeader("client-type", "diary-mobile")
                .addHeader("x-mes-role", "student")
                .build()
            MeshNetworkClient.noRedirectOkHttpClient.newCall(req).execute().use { resp ->
                val loc = resp.header("Location")?.trim()
                if (!loc.isNullOrBlank() &&
                    (CdzSolveClient.challengeOf(loc) != null || CdzFizikonClient.isFizikonUrl(loc))
                ) {
                    loc
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private suspend fun downloadQuestImages(
        context: Context,
        sessionManager: SessionManager,
        workId: String,
        imageRefs: List<QuestTaskImageRef>,
        refererUrl: String,
        clientCookieHeader: String?
    ): DownloadedQuestImages {
        if (imageRefs.isEmpty()) {
            return DownloadedQuestImages(emptyList(), emptyList())
        }

        var fallbackCookiesCache: String? = null
        suspend fun resolveFallbackCookies(): String {
            fallbackCookiesCache?.let { return it }
            val jar = CookieJarStore.collect(context, sessionManager)
            return (if (jar.isNotEmpty()) CdzCookieJar.header(jar) else "").also { fallbackCookiesCache = it }
        }
        val safeWorkPrefix = workId.replace(Regex("[^A-Za-z0-9_-]"), "").take(12).ifBlank { "q" }
        val images = mutableListOf<QuestPackImage>()
        val failed = mutableListOf<Pair<String, String>>()
        val effectiveReferer = refererUrl.ifBlank { CdzSolveClient.BASE }

        for ((idx, ref) in imageRefs.take(MAX_IMAGES_PER_QUEST).withIndex()) {
            val url = ref.url.trim()
            if (url.isBlank()) continue

            var bytes: ByteArray? = null
            var ext = "png"

            if (url.startsWith("data:", ignoreCase = true) && url.contains(";base64,")) {
                val mimePart = url.substringAfter("data:").substringBefore(";base64,").lowercase()
                val b64 = url.substringAfter(";base64,").trim()
                ext = mimeToExt(mimePart, "")
                if (!mimePart.contains("svg")) {
                    bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                }
            } else if (url.startsWith("http://") || url.startsWith("https://")) {
                val host = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
                val isSchoolHost = RegionRegistry.isKnownSchoolHost(host) ||
                    host.endsWith(".mos.ru", ignoreCase = true) ||
                    host.equals("uchebnik.mos.ru", ignoreCase = true)

                val reqBuilder = Request.Builder()
                    .url(url)
                    .get()
                    .header("Referer", effectiveReferer)
                    .header("User-Agent", BROWSER_UA)
                    .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")

                if (isSchoolHost) {
                    val cookieHdr = clientCookieHeader?.takeIf { it.isNotBlank() } ?: resolveFallbackCookies()
                    if (cookieHdr.isNotBlank()) {
                        reqBuilder.header("Cookie", cookieHdr)
                    }
                }

                runCatching {
                    imageHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                        val contentType = resp.header("Content-Type").orEmpty().lowercase()
                        if (resp.isSuccessful && !contentType.contains("text/html")) {
                            ext = mimeToExt(contentType, url)
                            bytes = resp.body?.bytes()
                        }
                    }
                }
            }

            val finalBytes = bytes
            val isSvg = ext.equals("svg", ignoreCase = true) ||
                url.substringBefore('?').endsWith(".svg", ignoreCase = true) ||
                url.startsWith("data:image/svg", ignoreCase = true)

            if (!isSvg &&
                finalBytes != null &&
                CdzCollageAndPackageHelper.isUsableRasterImage(finalBytes)
            ) {
                images += QuestPackImage(
                    fileName = "rest_${safeWorkPrefix}_${idx + 1}_${System.currentTimeMillis()}.$ext",
                    tag = ref.tag,
                    bytes = finalBytes,
                    taskNumbers = ref.taskNumbers
                )
            } else {
                val skippedTinyOrSvg = isSvg ||
                    (finalBytes != null && !CdzCollageAndPackageHelper.isTextOrVectorPayload(finalBytes))
                if (!skippedTinyOrSvg && (url.startsWith("http://") || url.startsWith("https://"))) {
                    failed += ref.tag to url
                }
            }
        }

        return DownloadedQuestImages(images = images, failedLinks = failed)
    }

    private fun mimeToExt(mime: String, fallbackUrl: String): String = when {
        mime.contains("svg") -> "svg"
        mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
        mime.contains("webp") -> "webp"
        mime.contains("gif") -> "gif"
        mime.contains("png") -> "png"
        fallbackUrl.substringBefore('?').endsWith(".jpg", ignoreCase = true) ||
            fallbackUrl.substringBefore('?').endsWith(".jpeg", ignoreCase = true) -> "jpg"
        fallbackUrl.substringBefore('?').endsWith(".webp", ignoreCase = true) -> "webp"
        fallbackUrl.substringBefore('?').endsWith(".gif", ignoreCase = true) -> "gif"
        else -> "png"
    }
}
