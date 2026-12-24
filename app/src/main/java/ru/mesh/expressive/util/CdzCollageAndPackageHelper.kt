package ru.mesh.expressive.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class CdzCollageImageInput(
    val bytes: ByteArray,
    val fileName: String,
    val tag: String,
    val taskNumbers: List<String>,
    val optionLabel: String? = null
)

data class GeneratedCdzCollage(
    val bitmap: Bitmap,
    val fileName: String,
    val cellLabels: List<String>
)

data class CdzSavedPackageResult(
    val taskCount: Int,
    val originalSavedCount: Int,
    val collageSavedCount: Int,
    val collageNames: List<String>,
    val originalsZipName: String? = null,
    val txtFileName: String?,
    val promptText: String
)

object CdzCollageAndPackageHelper {

    fun chunkIntoCollageGroups(
        items: List<CdzCollageImageInput>,
        maxPerCollage: Int = 4
    ): List<List<CdzCollageImageInput>> {
        if (items.isEmpty()) return emptyList()
        val safeChunk = maxPerCollage.coerceIn(1, 4)
        return items.chunked(safeChunk)
    }

    private val OPTION_TAG_REGEX = Regex(
        """(?:^|[,\s(])вариант\s+([a-z]{1,2}|\d{1,2})(?:\b|[:)\s,])""",
        RegexOption.IGNORE_CASE
    )
    private val STEM_TAG_REGEX = Regex(
        """(?:^|[,\s(])условие(?:\b|[:)\s,])""",
        RegexOption.IGNORE_CASE
    )

    private fun indexToLetter(index: Int): String {
        val safe = index.coerceAtLeast(0)
        if (safe < 26) return ('a' + safe).toString()
        val first = ('a' + (safe / 26) - 1)
        val second = ('a' + (safe % 26))
        return "$first$second"
    }

    private fun normalizeTasksKey(taskNumbers: List<String>): String =
        taskNumbers
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(",")

    fun inferOptionLabelFromTag(tag: String): String? {
        if (tag.isBlank()) return null
        OPTION_TAG_REGEX.find(tag)?.let { m ->
            return m.groupValues[1].lowercase(Locale.ROOT)
        }
        if (STEM_TAG_REGEX.containsMatchIn(tag)) {
            return "условие"
        }
        return null
    }

    fun buildCellLabels(items: List<CdzCollageImageInput>): List<String> {
        if (items.isEmpty()) return emptyList()

        val normalizedKeys = items.map { normalizeTasksKey(it.taskNumbers) }
        val resolvedExplicit = items.map { item ->
            item.optionLabel?.trim()?.takeIf { it.isNotBlank() } ?: inferOptionLabelFromTag(item.tag)
        }

        val taskCounts = HashMap<String, Int>()
        val explicitByTask = HashMap<String, MutableSet<String>>()
        for (i in items.indices) {
            val key = normalizedKeys[i]
            if (key.isNotBlank()) {
                taskCounts[key] = (taskCounts[key] ?: 0) + 1
                resolvedExplicit[i]?.let { opt ->
                    explicitByTask.getOrPut(key) { hashSetOf() }.add(opt.lowercase(Locale.ROOT))
                }
            }
        }

        val autoIndexByTask = HashMap<String, Int>()
        var noTaskIndex = 0

        return items.indices.map { i ->
            val key = normalizedKeys[i]
            val explicit = resolvedExplicit[i]
            when {
                key.isNotBlank() && explicit != null -> "Зад. $key · $explicit"
                key.isNotBlank() && (taskCounts[key] ?: 0) > 1 -> {
                    val used = explicitByTask.getOrPut(key) { hashSetOf() }
                    var nextIdx = autoIndexByTask[key] ?: 0
                    var letter = indexToLetter(nextIdx)
                    while (letter in used) {
                        nextIdx++
                        letter = indexToLetter(nextIdx)
                    }
                    used.add(letter)
                    autoIndexByTask[key] = nextIdx + 1
                    "Зад. $key · $letter"
                }
                key.isNotBlank() -> "Зад. $key"
                explicit != null -> "Фото $explicit"
                else -> "Фото ${indexToLetter(noTaskIndex++)}"
            }
        }
    }

    fun buildCellLabel(globalIndex: Int, item: CdzCollageImageInput): String {
        val tasksPart = normalizeTasksKey(item.taskNumbers)
        val opt = item.optionLabel?.trim()?.takeIf { it.isNotBlank() } ?: inferOptionLabelFromTag(item.tag)
        return when {
            tasksPart.isNotBlank() && opt != null -> "Зад. $tasksPart · $opt"
            tasksPart.isNotBlank() -> "Зад. $tasksPart"
            opt != null -> "Фото $opt"
            else -> "Фото ${indexToLetter(globalIndex)}"
        }
    }

    fun buildAiPackagePrompt(
        formattedTasksText: String,
        collageCellGroups: List<List<String>>,
        originalImagesCount: Int
    ): String = buildString {
        appendLine("Реши ВСЕ задания ЦДЗ ниже максимально точно.")
        appendLine("СТРОГИЙ ФОРМАТ (ТОЛЬКО СКРИПТ-БЛОК): НИКАКОГО текста, рассуждений или пояснений до и после блока — выведи ТОЛЬКО один моноширинный блок кода ```text ... ```.")
        if (collageCellGroups.isNotEmpty()) {
            appendLine()
            appendLine("Приложенные 2×2 коллажи с фото заданий (по ячейкам):")
            collageCellGroups.forEachIndexed { cIdx, cells ->
                appendLine("- Коллаж ${cIdx + 1}: ${cells.joinToString(", ")}")
            }
        } else if (originalImagesCount > 0) {
            appendLine("Изображений приложено: $originalImagesCount шт.")
        }
        appendLine()
        appendLine("ПРАВИЛА ВНУТРИ БЛОКА ```text ... ```:")
        appendLine("- Одна строка на задание строго вида `номер) ответ` — без **, без $, без пояснений.")
        appendLine("- выбор одного/нескольких вариантов: `1) a` или `1) a, c` (или точный текст ответа)")
        appendLine("- сопоставление / хронология / ребус: `2) 1-b, 2-a`")
        appendLine("- пропуски / выпадающие списки / таблица: значения по порядку через `;`, например `3) Москва; 1917`")
        appendLine("- порядок: `4) b, a, c` | группы: `5) Группа1: пункт1, пункт2; Группа2: пункт3` | число/слово: `6) 42`")
        appendLine()
        appendLine("Пример ответа (весь ответ целиком):")
        appendLine("```text")
        appendLine("1) a")
        appendLine("2) b, c")
        appendLine("3) 1-b, 2-a")
        appendLine("4) слово1; слово2")
        appendLine("5) 42")
        appendLine("```")
        appendLine()
        append(formattedTasksText.trim())
    }

    fun isTextOrVectorPayload(bytes: ByteArray): Boolean {
        if (bytes.size < 24) return true
        val head = bytes.take(128).toByteArray().toString(Charsets.UTF_8).trimStart().lowercase()
        return head.startsWith("<svg") ||
            head.startsWith("<?xml") ||
            head.startsWith("<html") ||
            head.startsWith("<!doctype") ||
            head.startsWith("{") ||
            head.startsWith("[")
    }

    fun isUsableRasterImage(
        bytes: ByteArray,
        minWidth: Int = 64,
        minHeight: Int = 64
    ): Boolean {
        if (isTextOrVectorPayload(bytes)) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds) }
        if (bounds.outWidth < minWidth || bounds.outHeight < minHeight) return false

        val sample = decodeSampledBitmap(bytes, 256, 256) ?: return false
        return try {
            val w = sample.width
            val h = sample.height
            if (w < 16 || h < 16) return false
            val steps = 10
            var opaquePixels = 0
            var minR = 255; var minG = 255; var minB = 255
            var maxR = 0; var maxG = 0; var maxB = 0
            for (sy in 0 until steps) {
                val py = ((sy + 0.5f) * h / steps).toInt().coerceIn(0, h - 1)
                for (sx in 0 until steps) {
                    val px = ((sx + 0.5f) * w / steps).toInt().coerceIn(0, w - 1)
                    val c = sample.getPixel(px, py)
                    val a = Color.alpha(c)
                    if (a > 16) {
                        opaquePixels++
                        val r = Color.red(c)
                        val g = Color.green(c)
                        val b = Color.blue(c)
                        if (r < minR) minR = r
                        if (g < minG) minG = g
                        if (b < minB) minB = b
                        if (r > maxR) maxR = r
                        if (g > maxG) maxG = g
                        if (b > maxB) maxB = b
                    }
                }
            }
            if (opaquePixels < 5) return false
            val spread = maxOf(maxR - minR, maxG - minG, maxB - minB)
            spread >= 8
        } finally {
            sample.recycle()
        }
    }

    fun renderPhotoCollage(
        group: List<CdzCollageImageInput>,
        startGlobalIndex: Int = 0,
        collageIndex: Int,
        totalCollages: Int,
        stamp: Long,
        precomputedLabels: List<String>? = null
    ): GeneratedCdzCollage? {
        val resolvedLabels = precomputedLabels?.takeIf { it.size == group.size } ?: buildCellLabels(group)
        val decodedItems = group.mapIndexedNotNull { idx, item ->
            val bmp = decodeSampledBitmap(item.bytes, 1000, 1000)
            if (bmp != null && bmp.width >= 32 && bmp.height >= 32) {
                Triple(item, bmp, resolvedLabels.getOrElse(idx) { buildCellLabel(startGlobalIndex + idx, item) })
            } else {
                null
            }
        }
        if (decodedItems.isEmpty()) return null

        val width = 1400
        val count = decodedItems.size.coerceIn(1, 4)
        val cols = if (count == 1) 1 else 2
        val rows = if (count <= 2) 1 else 2
        val headerHeight = 84f
        val footerHeight = 52f
        val outerPad = 24f
        val gap = 18f
        val cellW = (width - outerPad * 2f - gap * (cols - 1)) / cols
        val cellH = if (rows == 1) 660f else 620f
        val height = (headerHeight + rows * cellH + (rows - 1) * gap + outerPad + footerHeight).toInt()

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor("#F5F2FA"))

        val headerTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D1B20")
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headerBrandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6750A4")
            textSize = 26f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
        }
        val cellBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val cellBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D8D0EA")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CC1D1B20")
        }
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#49454F")
            textSize = 23f
        }

        val headerText = if (totalCollages > 1) {
            "Коллаж $collageIndex/$totalCollages • Фото ЦДЗ"
        } else {
            "Коллаж заданий ЦДЗ"
        }
        canvas.drawText(headerText, outerPad, 54f, headerTitlePaint)
        canvas.drawText("VibeДневник", width - outerPad, 52f, headerBrandPaint)

        val cellLabels = mutableListOf<String>()

        decodedItems.take(4).forEachIndexed { localIdx, (_, decoded, label) ->
            val col = localIdx % cols
            val row = localIdx / cols
            val left = outerPad + col * (cellW + gap)
            val top = headerHeight + row * (cellH + gap)
            val cellRect = RectF(left, top, left + cellW, top + cellH)
            canvas.drawRoundRect(cellRect, 22f, 22f, cellBgPaint)
            canvas.drawRoundRect(cellRect, 22f, 22f, cellBorderPaint)

            try {
                val innerPad = 12f
                val availW = (cellW - innerPad * 2f).coerceAtLeast(10f)
                val availH = (cellH - innerPad * 2f - 44f).coerceAtLeast(10f)
                val scale = minOf(availW / decoded.width.toFloat(), availH / decoded.height.toFloat())
                val drawW = decoded.width * scale
                val drawH = decoded.height * scale
                val dx = left + innerPad + (availW - drawW) / 2f
                val dy = top + innerPad + 42f + (availH - drawH) / 2f
                val matrix = Matrix().apply {
                    postScale(scale, scale)
                    postTranslate(dx, dy)
                }
                canvas.drawBitmap(decoded, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            } finally {
                decoded.recycle()
            }

            cellLabels += label
            val textW = badgeTextPaint.measureText(label)
            val badgeRect = RectF(left + 14f, top + 12f, left + 14f + textW + 24f, top + 50f)
            canvas.drawRoundRect(badgeRect, 18f, 18f, badgeBgPaint)
            canvas.drawText(label, left + 26f, top + 40f, badgeTextPaint)
        }

        canvas.drawText("Ячейки: ${cellLabels.joinToString(" • ")}", outerPad, height - 18f, footerPaint)
        val fileName = "cdz_collage_${collageIndex}_of_${totalCollages}_${stamp}.png"
        return GeneratedCdzCollage(bitmap = bmp, fileName = fileName, cellLabels = cellLabels)
    }

    fun saveCollageToGallery(
        context: Context,
        bytes: ByteArray,
        fileName: String,
        mimeType: String = "image/png"
    ): Uri? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/MeshExpressive")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
            }
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            uri
        } else {
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.cacheDir
            val dir = File(baseDir, "MeshExpressive").apply { mkdirs() }
            val outFile = File(dir, fileName)
            outFile.writeBytes(bytes)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        }
    }.getOrNull()

    fun buildOriginalsZipBytes(items: List<CdzCollageImageInput>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            val usedNames = hashSetOf<String>()
            items.forEachIndexed { idx, item ->
                val ext = item.fileName.substringAfterLast('.', "png").ifBlank { "png" }
                val taskTag = item.taskNumbers.firstOrNull()?.takeIf { it.isNotBlank() }?.let { "zad_$it" } ?: "img"
                var entryName = String.format(Locale.US, "%02d_%s.%s", idx + 1, taskTag, ext)
                if (!usedNames.add(entryName)) {
                    entryName = String.format(Locale.US, "%02d_%s_%d.%s", idx + 1, taskTag, System.nanoTime() % 1000, ext)
                }
                zos.putNextEntry(ZipEntry(entryName))
                zos.write(item.bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    fun saveOriginalsZipToDownloads(
        context: Context,
        fileName: String,
        items: List<CdzCollageImageInput>
    ): String? {
        if (items.isEmpty()) return null
        return runCatching {
            val zipBytes = buildOriginalsZipBytes(items)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/MeshExpressive")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(zipBytes)
                }
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            } else {
                val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                val dir = File(baseDir, "MeshExpressive").apply { mkdirs() }
                File(dir, fileName).writeBytes(zipBytes)
            }
            fileName
        }.getOrNull()
    }

    /**
     * Deletes any previous loose `cdz_orig_*` image entries owned by this app from MediaStore
     * so Samsung/Android Gallery contains only clean collages.
     */
    fun cleanupLegacyLooseOriginals(context: Context): Int {
        var deleted = 0
        val resolver = context.contentResolver
        val collections = buildList {
            add(MediaStore.Images.Media.EXTERNAL_CONTENT_URI to MediaStore.Images.Media.DISPLAY_NAME)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Downloads.EXTERNAL_CONTENT_URI to MediaStore.Downloads.DISPLAY_NAME)
            }
        }
        for ((collectionUri, nameCol) in collections) {
            runCatching {
                deleted += resolver.delete(
                    collectionUri,
                    "$nameCol LIKE ?",
                    arrayOf("cdz_orig_%")
                )
            }
        }
        return deleted
    }

    fun saveTasksTextFileToDownloads(
        context: Context,
        fileName: String,
        content: String
    ): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/MeshExpressive")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            }
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } else {
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            val dir = File(baseDir, "MeshExpressive").apply { mkdirs() }
            File(dir, fileName).writeText(content, Charsets.UTF_8)
        }
        fileName
    }.getOrNull()

    fun buildTxtFileContent(title: String, promptText: String): String {
        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        return buildString {
            appendLine("=== VibeДневник ===")
            appendLine("Дата выгрузки: $dateStr")
            if (title.isNotBlank()) appendLine("Название ЦДЗ: $title")
            appendLine()
            append(promptText)
        }
    }

    private fun decodeSampledBitmap(bytes: ByteArray, maxW: Int, maxH: Int): Bitmap? {
        if (bytes.isEmpty()) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        var inSample = 1
        while (opts.outWidth / inSample > maxW * 2 || opts.outHeight / inSample > maxH * 2) {
            inSample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = inSample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }
}
