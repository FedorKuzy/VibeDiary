package ru.mesh.expressive.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.repository.MoskvenokRepository
import ru.mesh.expressive.data.repository.MoskvenokSnapshot
import ru.mesh.expressive.util.MarksChangeLogStore
import ru.mesh.expressive.util.MoskvenokQrScheduleStore

/**
 * Compact Material 3 Home Screen & Lock Screen widget for 1-tap full-screen
 * 100%-brightness QR «Москвёнок».
 */
class MoskvenokQrWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        updateWidget(context, appWidgetManager, appWidgetId)
    }

    private fun updateWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int
    ) {
        runCatching {
            val openQrIntent = Intent(context, MainActivity::class.java).apply {
                action = MoskvenokQrScheduleStore.ACTION_OPEN_MOSKVENOK_QR
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openQrPendingIntent = PendingIntent.getActivity(
                context,
                REQUEST_CODE_OPEN_QR,
                openQrIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val isCompact = runCatching {
                appWidgetManager
                    .getAppWidgetOptions(appWidgetId)
                    .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 140) < 110
            }.getOrDefault(false)
            val detailsVisibility = if (isCompact) View.GONE else View.VISIBLE

            val cached = runCatching { MoskvenokRepository.hydrateFlowFromDisk(context) }.getOrNull()
            val subtitleText = formatWidgetSubtitle(cached)

            val views = RemoteViews(context.packageName, R.layout.widget_moskvenok_qr).apply {
                setOnClickPendingIntent(R.id.widget_moskvenok_qr_root, openQrPendingIntent)
                setTextViewText(R.id.widget_qr_title, TITLE_TEXT)
                setTextViewText(R.id.widget_qr_subtitle, subtitleText)
                runCatching { buildQrIconBitmap(context) }.getOrNull()?.let { bmp ->
                    setImageViewBitmap(R.id.widget_qr_icon, bmp)
                }
                setViewVisibility(R.id.widget_qr_text_container, detailsVisibility)
                setViewVisibility(R.id.widget_qr_chevron, detailsVisibility)
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    private fun buildQrIconBitmap(context: Context): Bitmap {
        val sizePx = (28f * context.resources.displayMetrics.density).toInt().coerceIn(72, 144)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val color = context.getColor(R.color.widget_pill_text)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.085f
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }

        val unit = sizePx / 24f
        val corner = unit * 1.4f

        fun drawFinder(left: Float, top: Float) {
            val outer = RectF(
                left * unit,
                top * unit,
                (left + 8f) * unit,
                (top + 8f) * unit
            )
            canvas.drawRoundRect(outer, corner, corner, strokePaint)
            val inner = RectF(
                (left + 2.6f) * unit,
                (top + 2.6f) * unit,
                (left + 5.4f) * unit,
                (top + 5.4f) * unit
            )
            canvas.drawRoundRect(inner, unit * 0.6f, unit * 0.6f, fillPaint)
        }

        // Three classic QR finder patterns
        drawFinder(2f, 2f)
        drawFinder(14f, 2f)
        drawFinder(2f, 14f)

        // Bottom-right QR data modules
        fun drawDot(x: Float, y: Float, w: Float = 2.6f, h: Float = 2.6f) {
            canvas.drawRoundRect(
                RectF(x * unit, y * unit, (x + w) * unit, (y + h) * unit),
                unit * 0.55f,
                unit * 0.55f,
                fillPaint
            )
        }
        drawDot(13.5f, 13.5f)
        drawDot(17.5f, 13.5f, 4.5f, 2.6f)
        drawDot(13.5f, 17.5f, 2.6f, 4.5f)
        drawDot(17.5f, 17.5f)
        drawDot(19.4f, 19.4f)

        return bitmap
    }

    companion object {
        private const val REQUEST_CODE_OPEN_QR = 509
        private const val TITLE_TEXT = "QR «Москвёнок»"
        private const val SUBTITLE_TEXT = "1 тап — проход (100% яркость)"

        internal fun formatWidgetSubtitle(
            cached: MoskvenokSnapshot?,
            nowMs: Long = System.currentTimeMillis()
        ): String {
            if (cached == null || !cached.enabled || cached.barcodePayload.isNullOrBlank() || cached.fetchedAtMs <= 0L) {
                return SUBTITLE_TEXT
            }
            val fetchedIso = MoskvenokQrScheduleStore.formatEpochIsoDate(cached.fetchedAtMs)
            val todayIso = MoskvenokQrScheduleStore.formatEpochIsoDate(nowMs)
            val isExpired = cached.validTimeMs > 0L && nowMs >= cached.fetchedAtMs + cached.validTimeMs
            return when {
                fetchedIso != todayIso ->
                    "QR от ${MarksChangeLogStore.formatShortRuDate(fetchedIso)} · 1 тап (обновить)"
                isExpired ->
                    "QR истёк (${MoskvenokQrScheduleStore.formatEpochHm(cached.fetchedAtMs)}) · 1 тап"
                else ->
                    "QR от ${MoskvenokQrScheduleStore.formatEpochHm(cached.fetchedAtMs)} · 1 тап (100%)"
            }
        }

        fun requestUpdate(context: Context?) {
            val appCtx = context?.applicationContext ?: return
            runCatching {
                val manager = AppWidgetManager.getInstance(appCtx)
                val ids = manager.getAppWidgetIds(ComponentName(appCtx, MoskvenokQrWidgetProvider::class.java))
                if (ids.isEmpty()) return
                MoskvenokQrWidgetProvider().onUpdate(appCtx, manager, ids)
            }
        }
    }
}
