package ru.mesh.expressive.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.CalendarContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import ru.mesh.expressive.data.model.LessonScheduleItem
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object ScheduleExportHelper {

    fun formatScheduleDayTitle(dateStr: String): String {
        val parsed = runCatching { LocalDate.parse(dateStr.trim().take(10)) }.getOrNull() ?: return dateStr
        val pattern = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale("ru"))
        return parsed.format(pattern).replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale("ru")) else it.toString()
        }
    }

    fun formatScheduleAsText(
        dateStr: String,
        dayTitle: String,
        lessons: List<LessonScheduleItem>
    ): String = buildString {
        val header = dayTitle.ifBlank { formatScheduleDayTitle(dateStr) }
        appendLine("📅 Расписание: $header")
        if (lessons.isEmpty()) {
            appendLine("Уроков нет")
        } else {
            lessons.forEach { lesson ->
                val num = if (lesson.lessonNumber > 0) "${lesson.lessonNumber}. " else "• "
                val time = when {
                    lesson.startTime.isNotBlank() && lesson.endTime.isNotBlank() -> "${lesson.startTime}–${lesson.endTime} "
                    lesson.startTime.isNotBlank() -> "${lesson.startTime} "
                    else -> ""
                }
                val tags = buildList {
                    if (lesson.isCanceled) add("ОТМЕНЁН")
                    if (lesson.isReplaced && !lesson.isCanceled) add("ЗАМЕНА")
                    if (lesson.room.isNotBlank()) add("каб. ${lesson.room}")
                }
                val tagsStr = if (tags.isNotEmpty()) " (${tags.joinToString(", ")})" else ""
                appendLine("$num$time${lesson.subject}$tagsStr")
                if (!lesson.homework.isNullOrBlank()) {
                    appendLine("   ДЗ: ${lesson.homework.trim().replace("\n", " ")}")
                }
            }
        }
        appendLine()
        append("VibeДневник")
    }

    internal fun computeLessonEpochMillis(dateStr: String, hm: String): Long? {
        val date = runCatching { LocalDate.parse(dateStr.trim().take(10)) }.getOrNull() ?: return null
        val cleanHm = hm.trim().take(5)
        val time = runCatching { LocalTime.parse(cleanHm) }.getOrNull() ?: return null
        return LocalDateTime.of(date, time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    fun buildCalendarLessonIntent(lesson: LessonScheduleItem, dateStr: String): Intent {
        val startMs = computeLessonEpochMillis(dateStr, lesson.startTime)
            ?: computeLessonEpochMillis(dateStr, "08:30")
            ?: System.currentTimeMillis()
        val endMs = computeLessonEpochMillis(dateStr, lesson.endTime)
            ?: (startMs + 45L * 60L * 1000L)

        val descParts = mutableListOf<String>()
        if (lesson.teacherName.isNotBlank()) descParts += "Учитель: ${lesson.teacherName}"
        if (!lesson.topic.isNullOrBlank()) descParts += "Тема: ${lesson.topic}"
        if (!lesson.homework.isNullOrBlank()) descParts += "ДЗ: ${lesson.homework}"
        if (lesson.isReplaced) descParts += "Замена урока"

        return Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            putExtra(CalendarContract.Events.TITLE, lesson.subject.ifBlank { "Урок" })
            if (lesson.room.isNotBlank()) {
                putExtra(CalendarContract.Events.EVENT_LOCATION, "каб. ${lesson.room}")
            }
            if (descParts.isNotEmpty()) {
                putExtra(CalendarContract.Events.DESCRIPTION, descParts.joinToString("\n"))
            }
        }
    }

    /**
     * Канонический ключ личной заметки к уроку (общий для карточки расписания и листа деталей).
     */
    fun buildLessonNoteKey(lesson: LessonScheduleItem, fallbackDate: String = ""): String {
        val datePart = lesson.date.trim().take(10).ifBlank { fallbackDate.trim().take(10) }
        val subjPart = lesson.subject.trim().lowercase(Locale.ROOT)
        val timePart = lesson.startTime.trim().take(5)
        return "$datePart|$subjPart|$timePart"
    }

    fun buildShareTextIntent(text: String): Intent {
        val base = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        return Intent.createChooser(base, "Поделиться расписанием")
    }

    fun buildShareImageIntent(uri: Uri): Intent {
        val base = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(base, "Поделиться карточкой расписания")
    }

    fun renderScheduleCardBitmap(
        dateStr: String,
        dayTitle: String,
        lessons: List<LessonScheduleItem>
    ): Bitmap {
        val width = 1080
        val padding = 48f
        val rowHeight = 118f
        val rowGap = 18f
        val headerHeight = 165f
        val footerHeight = 90f
        val visibleLessons = lessons.take(12)
        val bodyHeight = if (visibleLessons.isEmpty()) 140f else visibleLessons.size * (rowHeight + rowGap)
        val height = (headerHeight + bodyHeight + footerHeight + padding * 2).toInt().coerceAtLeast(460)

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor("#F5F2FA"))

        val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EADDFF") }
        val canceledBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDECEC") }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6750A4")
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D1B20")
            textSize = 44f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#49454F")
            textSize = 28f
        }
        val subjectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D1B20")
            textSize = 32f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#49454F")
            textSize = 24f
        }
        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6750A4")
            textSize = 26f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#21005D")
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val footerBrandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6750A4")
            textSize = 28f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
        }

        val resolvedHeader = dayTitle.ifBlank { formatScheduleDayTitle(dateStr) }
        val pillRect = RectF(padding, padding, padding + 240f, padding + 48f)
        canvas.drawRoundRect(pillRect, 24f, 24f, pillBgPaint)
        canvas.drawText("VibeДневник", padding + 22f, padding + 33f, badgePaint)

        canvas.drawText(ellipsize(resolvedHeader, 36), padding, padding + 108f, titlePaint)
        canvas.drawText("Уроков: ${lessons.size}", padding, padding + 148f, subtitlePaint)

        var y = padding + headerHeight
        if (visibleLessons.isEmpty()) {
            val emptyRect = RectF(padding, y, width - padding, y + 110f)
            canvas.drawRoundRect(emptyRect, 26f, 26f, cardBgPaint)
            canvas.drawText("Уроков на этот день нет", padding + 32f, y + 66f, subtitlePaint)
            y += 130f
        } else {
            visibleLessons.forEach { lesson ->
                val rowRect = RectF(padding, y, width - padding, y + rowHeight)
                canvas.drawRoundRect(
                    rowRect,
                    28f,
                    28f,
                    if (lesson.isCanceled) canceledBgPaint else cardBgPaint
                )

                val numText = if (lesson.lessonNumber > 0) "${lesson.lessonNumber}" else "•"
                canvas.drawText(numText, padding + 28f, y + 68f, accentPaint)

                val subjText = ellipsize(lesson.subject.ifBlank { "Урок" }, 34)
                subjectPaint.color = if (lesson.isCanceled) Color.parseColor("#B3261E") else Color.parseColor("#1D1B20")
                canvas.drawText(subjText, padding + 84f, y + 52f, subjectPaint)

                val metaParts = buildList {
                    if (lesson.isCanceled) add("Отменён")
                    if (lesson.isReplaced && !lesson.isCanceled) add("Замена")
                    if (lesson.room.isNotBlank()) add("каб. ${lesson.room}")
                    if (!lesson.homework.isNullOrBlank()) add("ДЗ: ${lesson.homework.trim().replace("\n", " ")}")
                }
                val metaStr = ellipsize(metaParts.joinToString(" • ").ifBlank { lesson.teacherName }, 48)
                canvas.drawText(metaStr, padding + 84f, y + 90f, metaPaint)

                val timeStr = when {
                    lesson.startTime.isNotBlank() && lesson.endTime.isNotBlank() -> "${lesson.startTime}–${lesson.endTime}"
                    lesson.startTime.isNotBlank() -> lesson.startTime
                    else -> ""
                }
                canvas.drawText(timeStr, width - padding - 24f, y + 56f, timePaint)
                y += rowHeight + rowGap
            }
        }

        val footerY = (height - padding + 4f)
        canvas.drawText("Экспорт расписания", padding, footerY, metaPaint)
        canvas.drawText("VibeДневник", width - padding, footerY, footerBrandPaint)
        return bmp
    }

    fun saveBitmapToGalleryAndGetUri(
        context: Context,
        bitmap: Bitmap,
        fileName: String
    ): Uri? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/MeshExpressive")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                uri
            } else {
                val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.cacheDir
                val dir = File(baseDir, "MeshExpressive").apply { mkdirs() }
                val outFile = File(dir, fileName)
                FileOutputStream(outFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            }
        }.getOrNull()
    }

    private fun ellipsize(input: String, maxLen: Int): String {
        val clean = input.trim()
        return if (clean.length <= maxLen) clean else clean.take((maxLen - 1).coerceAtLeast(1)) + "…"
    }
}
