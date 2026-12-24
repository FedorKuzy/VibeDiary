package ru.mesh.expressive.feature.cdz

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.repository.CdzSolveClient
import ru.mesh.expressive.util.CdzCollageAndPackageHelper
import ru.mesh.expressive.util.CdzCollageImageInput
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

internal enum class CdzImageDestination {
    COLLAGE_2X2_GALLERY,
    GALLERY_AND_TEXT,
    CLIPBOARD_HISTORY,
    TEXT_ONLY,
}

internal data class PreparedNativeCdzImage(
    val bytes: ByteArray,
    val mimeType: String,
    val fileName: String,
    val tag: String,
    val taskNumbers: List<String>,
    val optionLabel: String? = null,
)

internal data class CdzAiPreparedState(
    val extracted: CdzExtractedExport,
    val preparedImages: List<PreparedNativeCdzImage>,
    val failedLinks: List<String>,
) {
    val totalFoundImages: Int get() = extracted.imagesArray.length()
}

private val cdzExportHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
}

private val TASK_NUM_REGEX = Regex("""Задание\s+(\d{1,3})""", RegexOption.IGNORE_CASE)

private fun exportOptionLetter(index: Int): String {
    val safe = index.coerceAtLeast(0)
    if (safe < 26) return ('a' + safe).toString()
    val first = ('a' + (safe / 26) - 1)
    val second = ('a' + (safe % 26))
    return "$first$second"
}

private fun collectQuestionBlockImageUrls(block: JSONObject, out: MutableList<String>) {
    if (cdzAtomicMediaType(block) == "image" || block.optString("type") == "content/image") {
        val raw = block.optString("relative_url")
            .ifBlank { block.optString("file_url") }
            .ifBlank { block.optString("url") }
            .ifBlank { block.optString("preview_url") }
        val full = cdzAbsoluteUrl(raw)
        if (full.isNotBlank()) out += full
    }
    val content = block.optJSONArray("content")
    if (content != null) {
        for (pIdx in 0 until content.length()) {
            val part = content.optJSONObject(pIdx) ?: continue
            collectQuestionBlockImageUrls(part, out)
        }
    }
}

/**
 * Maps each image URL in [tasks] to its prompt-matching option label (`a`, `b`, `c`, ...,
 * or `"условие"` when a task has both stem and option images).
 */
private fun buildImageOptionLabelMap(tasks: List<CdzTask>): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    tasks.forEach { task ->
        val stemUrls = mutableListOf<String>()
        for (bIdx in 0 until task.question.length()) {
            val block = task.question.optJSONObject(bIdx) ?: continue
            collectQuestionBlockImageUrls(block, stemUrls)
        }

        var hasOptionImages = false
        fun recordOptionImage(rawUrl: String, label: String) {
            if (rawUrl.isBlank()) return
            val full = cdzAbsoluteUrl(rawUrl)
            if (full.isBlank()) return
            hasOptionImages = true
            result.putIfAbsent(full, label)
        }

        val parsedOptions = parseOptions(task.answer)
        when {
            task.type == "answer/match" -> {
                val left = parsedOptions.filter { it.source }
                val right = parsedOptions.filterNot { it.source }
                left.forEachIndexed { i, opt -> recordOptionImage(opt.imageUrl, exportOptionLetter(i)) }
                right.forEachIndexed { i, opt -> recordOptionImage(opt.imageUrl, (i + 1).toString()) }
            }
            task.type == "answer/groups" -> {
                val groups = parsedOptions.filter { it.isGroup }
                val items = parsedOptions.filterNot { it.isGroup }
                groups.forEachIndexed { i, opt -> recordOptionImage(opt.imageUrl, "G${i + 1}") }
                items.forEachIndexed { i, opt -> recordOptionImage(opt.imageUrl, exportOptionLetter(i)) }
            }
            isInlineChoice(task.type) -> {
                parseInlineChoices(task.answer).forEach { choice ->
                    choice.options.forEachIndexed { oIdx, opt ->
                        recordOptionImage(opt.imageUrl, exportOptionLetter(oIdx))
                    }
                }
            }
            task.type == "answer/order/multiple" -> {
                parseOrderMultiple(task.answer).forEach { group ->
                    group.options.forEachIndexed { oIdx, opt ->
                        recordOptionImage(opt.imageUrl, exportOptionLetter(oIdx))
                    }
                }
            }
            else -> {
                parsedOptions.forEachIndexed { oIdx, opt ->
                    recordOptionImage(opt.imageUrl, exportOptionLetter(oIdx))
                }
            }
        }

        parseGrid(task.answer)?.let { grid ->
            grid.rows.forEach { r ->
                grid.columns.forEach { c ->
                    val cell = grid.cell(r, c) ?: return@forEach
                    if (cell.imageUrl.isNotBlank()) {
                        recordOptionImage(cell.imageUrl, "$r,$c")
                    }
                    cell.options.forEachIndexed { oIdx, opt ->
                        recordOptionImage(opt.imageUrl, exportOptionLetter(oIdx))
                    }
                }
            }
        }

        if (hasOptionImages) {
            stemUrls.forEach { stemUrl ->
                result.putIfAbsent(stemUrl, "условие")
            }
        }
    }
    return result
}

/**
 * Скачивает и подготавливает все изображения из текущего набора заданий ЦДЗ.
 */
internal suspend fun prepareNativeCdzAiAssets(
    context: Context,
    pageUrl: String,
    tasks: List<CdzTask>,
    cookieHeader: String? = null,
): CdzAiPreparedState = withContext(Dispatchers.IO) {
    val extracted = collectCdzImages(tasks)
    if (extracted.imagesArray.length() == 0) {
        return@withContext CdzAiPreparedState(
            extracted = extracted,
            preparedImages = emptyList(),
            failedLinks = emptyList(),
        )
    }
    val referer = pageUrl.ifBlank { CdzSolveClient.BASE }
    val optionLabelsByUrl = buildImageOptionLabelMap(tasks)
    val prepared = mutableListOf<PreparedNativeCdzImage>()
    val failed = mutableListOf<String>()

    for (idx in 0 until extracted.imagesArray.length()) {
        val obj = extracted.imagesArray.optJSONObject(idx) ?: continue
        val url = obj.optString("url").trim()
        val tag = obj.optString("tag").trim().ifBlank { "Изображение ${idx + 1}" }
        if (url.isBlank()) continue
        val taskNums = TASK_NUM_REGEX.findAll(tag).map { it.groupValues[1] }.distinct().toList()
        val optionLabel = optionLabelsByUrl[url] ?: CdzCollageAndPackageHelper.inferOptionLabelFromTag(tag)

        val downloaded = runCatching {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("Referer", referer)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                .apply {
                    if (!cookieHeader.isNullOrBlank()) header("Cookie", cookieHeader)
                }
                .build()
            cdzExportHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (!CdzCollageAndPackageHelper.isUsableRasterImage(bytes)) return@use null
                val ct = resp.header("Content-Type").orEmpty().substringBefore(';').trim()
                val mime = if (ct.startsWith("image/", ignoreCase = true)) ct else "image/png"
                val ext = when {
                    mime.contains("jpeg", true) || mime.contains("jpg", true) -> "jpg"
                    mime.contains("webp", true) -> "webp"
                    else -> "png"
                }
                PreparedNativeCdzImage(
                    bytes = bytes,
                    mimeType = mime,
                    fileName = "cdz_img_${idx + 1}_${System.currentTimeMillis()}.$ext",
                    tag = tag,
                    taskNumbers = taskNums,
                    optionLabel = optionLabel,
                )
            }
        }.getOrNull()

        if (downloaded != null) {
            prepared += downloaded
        } else {
            failed += if (tag.isNotBlank()) "$tag — $url" else url
        }
    }

    CdzAiPreparedState(
        extracted = extracted,
        preparedImages = prepared,
        failedLinks = failed,
    )
}

/**
 * Копирует скрипт-промпт в буфер и при наличии изображений сохраняет
 * их в виде 2x2 коллажей ([CdzCollageAndPackageHelper]), оригиналов в галерее
 * или в историю буфера обмена.
 */
internal suspend fun performCdzAiExport(
    context: Context,
    title: String,
    tasks: List<CdzTask>,
    mode: CdzPromptMode = CdzPromptMode.SCRIPT,
    assets: CdzAiPreparedState?,
    destination: CdzImageDestination,
    studentClassName: String? = null,
): String {
    val extracted = assets?.extracted ?: collectCdzImages(tasks)
    val prepared = assets?.preparedImages.orEmpty()
    val failed = assets?.failedLinks.orEmpty()
    val effectiveMode = CdzPromptMode.SCRIPT
    val resolvedClassName = studentClassName?.takeIf { it.isNotBlank() }
        ?: runCatching { SessionManager(context).cachedProfile?.className }.getOrNull()

    val promptText = buildCdzPromptText(
        title = title,
        tasks = tasks,
        mode = effectiveMode,
        copiedImagesCount = if (destination == CdzImageDestination.TEXT_ONLY) 0 else prepared.size,
        failedImageLinks = if (destination == CdzImageDestination.TEXT_ONLY) {
            (0 until extracted.imagesArray.length()).mapNotNull { idx ->
                val obj = extracted.imagesArray.optJSONObject(idx) ?: return@mapNotNull null
                val tag = obj.optString("tag")
                val url = obj.optString("url")
                if (url.isBlank()) null else "$tag — $url"
            }
        } else {
            failed
        },
        imageTagsByTask = extracted.imageTagsByTask,
        studentClassName = resolvedClassName,
    )

    val modeLabel = "Скрипт-промпт"

    return when {
        prepared.isEmpty() || destination == CdzImageDestination.TEXT_ONLY -> {
            withContext(Dispatchers.Main) { copyPlainText(context, promptText) }
            if (failed.isNotEmpty() && destination != CdzImageDestination.TEXT_ONLY) {
                "$modeLabel скопирован (фото не скачались: ${failed.size}, ссылки в тексте)"
            } else {
                "$modeLabel скопирован (${tasks.size} зад.)"
            }
        }

        destination == CdzImageDestination.COLLAGE_2X2_GALLERY -> {
            val (collageCount, cellGroups) = withContext(Dispatchers.IO) {
                val inputs = prepared.map { img ->
                    CdzCollageImageInput(
                        bytes = img.bytes,
                        fileName = img.fileName,
                        tag = img.tag,
                        taskNumbers = img.taskNumbers,
                        optionLabel = img.optionLabel,
                    )
                }
                val allCellLabels = CdzCollageAndPackageHelper.buildCellLabels(inputs)
                val groups = CdzCollageAndPackageHelper.chunkIntoCollageGroups(inputs, maxPerCollage = 4)
                val stamp = System.currentTimeMillis()
                var saved = 0
                val labels = mutableListOf<List<String>>()
                var globalIdx = 0
                groups.forEachIndexed { cIdx, group ->
                    val groupLabels = allCellLabels.subList(
                        globalIdx,
                        (globalIdx + group.size).coerceAtMost(allCellLabels.size)
                    )
                    val collage = CdzCollageAndPackageHelper.renderPhotoCollage(
                        group = group,
                        startGlobalIndex = globalIdx,
                        collageIndex = cIdx + 1,
                        totalCollages = groups.size,
                        stamp = stamp,
                        precomputedLabels = groupLabels,
                    )
                    globalIdx += group.size
                    if (collage != null) {
                        try {
                            val out = ByteArrayOutputStream()
                            collage.bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
                            val uri = CdzCollageAndPackageHelper.saveCollageToGallery(
                                context = context,
                                bytes = out.toByteArray(),
                                fileName = collage.fileName,
                            )
                            if (uri != null) {
                                saved++
                                labels += collage.cellLabels
                            }
                        } finally {
                            collage.bitmap.recycle()
                        }
                    }
                }
                saved to labels
            }
            val finalPrompt = if (cellGroups.isNotEmpty()) {
                val header = buildString {
                    appendLine("Приложенные 2x2 коллажи (Pictures/MeshExpressive):")
                    cellGroups.forEachIndexed { idx, cells ->
                        appendLine("- Коллаж ${idx + 1}: ${cells.joinToString(", ")}")
                    }
                    appendLine()
                }
                header + promptText
            } else {
                promptText
            }
            withContext(Dispatchers.Main) { copyPlainText(context, finalPrompt) }
            if (collageCount > 0) {
                "$modeLabel в буфере, 2x2 коллажей в галерее: $collageCount"
            } else {
                "$modeLabel скопирован (не удалось сохранить коллажи)"
            }
        }

        destination == CdzImageDestination.GALLERY_AND_TEXT -> {
            val savedCount = withContext(Dispatchers.IO) {
                var count = 0
                prepared.forEach { img ->
                    val uri = CdzCollageAndPackageHelper.saveCollageToGallery(
                        context = context,
                        bytes = img.bytes,
                        fileName = img.fileName,
                        mimeType = img.mimeType,
                    )
                    if (uri != null) count++
                }
                count
            }
            withContext(Dispatchers.Main) { copyPlainText(context, promptText) }
            if (savedCount > 0) {
                "$modeLabel в буфере, в галерее фото: $savedCount"
            } else {
                "$modeLabel скопирован (не удалось сохранить фото в галерею)"
            }
        }

        destination == CdzImageDestination.CLIPBOARD_HISTORY -> {
            val uris = withContext(Dispatchers.IO) {
                prepared.mapNotNull { img -> saveTempImageToMediaStore(context, img) }
            }
            withContext(Dispatchers.Main) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                uris.forEachIndexed { idx, uri ->
                    runCatching {
                        clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, "ЦДЗ фото ${idx + 1}", uri))
                    }
                }
                copyPlainText(context, promptText)
            }
            "$modeLabel и фото (${uris.size} шт.) отправлены в буфер"
        }

        else -> {
            withContext(Dispatchers.Main) { copyPlainText(context, promptText) }
            "$modeLabel скопирован"
        }
    }
}

private fun saveTempImageToMediaStore(context: Context, img: PreparedNativeCdzImage): Uri? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, img.fileName)
            put(MediaStore.Images.Media.MIME_TYPE, img.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/MeshExpressive")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use { it.write(img.bytes) }
        val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        resolver.update(uri, done, null, null)
        uri
    } else {
        val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.cacheDir
        val dir = File(baseDir, "MeshExpressive").apply { mkdirs() }
        val outFile = File(dir, img.fileName)
        outFile.writeBytes(img.bytes)
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }
}.getOrNull()

private fun copyPlainText(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("ЦДЗ промпт", text))
}
