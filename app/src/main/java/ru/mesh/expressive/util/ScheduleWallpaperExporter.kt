package ru.mesh.expressive.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import ru.mesh.expressive.data.model.LessonScheduleItem
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate

/**
 * Экспорт расписания недели в PNG-обои для экрана блокировки (1080×2340, идея из ClassUp).
 * Учитывает безопасную верхнюю зону под часы One UI / Android Lock Screen.
 */
object ScheduleWallpaperExporter {

    private val DAY_NAMES = listOf("ПН", "ВТ", "СР", "ЧТ", "ПТ", "СБ")

    fun exportAndShareLockScreenWallpaper(
        context: Context,
        weekSchedule: Map<String, List<LessonScheduleItem>>,
        title: String = "Моё расписание"
    ): Boolean = runCatching {
        val width = 1080
        val height = 2340
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // Глубокий Aurora-градиент
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(0xFF0A0F1F.toInt(), 0xFF121C3A.toInt(), 0xFF0B1020.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // Заголовок под часами экрана блокировки (отступ 520px сверху)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFEAF0FF.toInt()
            textSize = 48f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF94A3B8.toInt()
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        canvas.drawText(title, 56f, 540f, titlePaint)
        canvas.drawText("VibeДневник • Недельная сетка", 56f, 582f, subtitlePaint)

        val sortedDays = weekSchedule.entries
            .sortedBy { it.key }
            .filter { it.value.any { l -> !l.isCanceled && l.subject.isNotBlank() } }
            .take(6)

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC17213B.toInt() }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x447C9CFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val dayHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8AB4FF.toInt()
            textSize = 30f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val lessonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF1F5F9.toInt()
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF94A3B8.toInt()
            textSize = 21f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        // 2 колонки × 3 ряда карточек дней
        val cols = 2
        val marginX = 44f
        val gapX = 24f
        val gapY = 24f
        val cardW = (width - marginX * 2 - gapX) / cols
        val cardH = 490f
        val startY = 625f

        sortedDays.forEachIndexed { idx, (dateIso, rawLessons) ->
            val col = idx % cols
            val row = idx / cols
            val left = marginX + col * (cardW + gapX)
            val top = startY + row * (cardH + gapY)
            val rect = RectF(left, top, left + cardW, top + cardH)
            canvas.drawRoundRect(rect, 32f, 32f, cardPaint)
            canvas.drawRoundRect(rect, 32f, 32f, borderPaint)

            val dayLabel = runCatching {
                val d = LocalDate.parse(dateIso.take(10))
                val dow = (d.dayOfWeek.value - 1).coerceIn(0, 5)
                "${DAY_NAMES[dow]} • ${d.dayOfMonth}.${d.monthValue.toString().padStart(2, '0')}"
            }.getOrDefault(dateIso.take(10))
            canvas.drawText(dayLabel, left + 24f, top + 48f, dayHeaderPaint)

            val lessons = rawLessons.filter { !it.isCanceled && it.subject.isNotBlank() }.take(8)
            var y = top + 92f
            lessons.forEachIndexed { lIdx, lesson ->
                val cleanSubj = lesson.subject.trim().let {
                    if (it.length > 20) it.take(19) + "…" else it
                }
                val line = "${lIdx + 1}. $cleanSubj"
                canvas.drawText(line, left + 24f, y, lessonPaint)
                val meta = buildString {
                    if (lesson.startTime.isNotBlank()) append(lesson.startTime)
                    if (lesson.room.isNotBlank()) {
                        if (isNotEmpty()) append(" • ")
                        append("к.${lesson.room}")
                    }
                }
                if (meta.isNotBlank()) {
                    canvas.drawText(meta, left + 28f, y + 23f, metaPaint)
                }
                y += 48f
            }
        }

        val outDir = File(context.cacheDir, "shared_wallpapers").apply { mkdirs() }
        val file = File(outDir, "vibediary_schedule_wallpaper.png")
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        bmp.recycle()

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Обои с расписанием — VibeДневник")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Сохранить или отправить обои с расписанием"))
        true
    }.getOrDefault(false)
}
