package ru.mesh.expressive.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.CustomWidgetConfig
import ru.mesh.expressive.data.local.CustomWidgetStyle
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.local.VibeAdvancedSettingsStore
import ru.mesh.expressive.ui.viewmodel.MainTab
import ru.mesh.expressive.ui.widgets.WidgetExtras
import ru.mesh.expressive.ui.widgets.WidgetStateReader
import ru.mesh.expressive.util.MealsCycleStore
import ru.mesh.expressive.util.MoskvenokQrScheduleStore
import ru.mesh.expressive.util.ScheduleChangeDetector
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalTime
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Кэшированный снимок данных для кастомного виджета рабочего стола.
 * Все поля аннотированы [@SerializedName] для безопасности при R8-обфускации.
 */
data class CustomWidgetSnapshot(
    @SerializedName("nextLessonTitle")
    val nextLessonTitle: String = "",
    @SerializedName("nextLessonSubtitle")
    val nextLessonSubtitle: String = "",
    @SerializedName("nextLessonBadge")
    val nextLessonBadge: String = "",
    @SerializedName("gpaText")
    val gpaText: String = "",
    @SerializedName("hotPointsText")
    val hotPointsText: String = "",
    @SerializedName("hotPointsCount")
    val hotPointsCount: Int = 0,
    @SerializedName("homeworkSummary")
    val homeworkSummary: String = "",
    @SerializedName("homeworkSubtitle")
    val homeworkSubtitle: String = "",
    @SerializedName("todayMealSummary")
    val todayMealSummary: String = "",
    @SerializedName("holidaysTitle")
    val holidaysTitle: String = "",
    @SerializedName("holidaysBadge")
    val holidaysBadge: String = "",
    @SerializedName("updatedAt")
    val updatedAt: String = "",
)

/**
 * Кастомный настраиваемый виджет рабочего стола (2×2 … 5×4) на базе классического
 * [AppWidgetProvider] + [RemoteViews] (100% устойчивый, без накладных расходов Glance).
 *
 * Читает конфигурацию [CustomWidgetConfig] из [VibeAdvancedSettingsStore] и кэшированный
 * снимок из `SharedPreferences("vibe_custom_widget_data")` (с автоматическим живым fallback
 * из [WidgetStateReader], [NextLessonCompactWidgetProvider] и [MealsCycleStore]).
 */
class CustomDashboardWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_CUSTOM_WIDGET) {
            requestUpdateAll(context)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val config = runCatching {
            VibeAdvancedSettingsStore.load(context).customWidget.normalized()
        }.getOrDefault(CustomWidgetConfig())
        val snapshot = runCatching {
            loadEffectiveSnapshot(context)
        }.getOrDefault(CustomWidgetSnapshot())

        for (appWidgetId in appWidgetIds) {
            runCatching {
                updateSingleWidget(context, appWidgetManager, appWidgetId, config, snapshot)
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val config = runCatching {
            VibeAdvancedSettingsStore.load(context).customWidget.normalized()
        }.getOrDefault(CustomWidgetConfig())
        val snapshot = runCatching {
            loadEffectiveSnapshot(context)
        }.getOrDefault(CustomWidgetSnapshot())
        runCatching {
            updateSingleWidget(context, appWidgetManager, appWidgetId, config, snapshot, newOptions)
        }
    }

    private fun updateSingleWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        config: CustomWidgetConfig,
        snapshot: CustomWidgetSnapshot,
        optionsOverride: Bundle? = null,
    ) {
        val options = optionsOverride ?: appWidgetManager.getAppWidgetOptions(appWidgetId)
        val minWidthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 260).coerceIn(110, 520)
        val minHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 140).coerceIn(110, 420)
        val isSmallSize = minWidthDp < 185 || minHeightDp < 155
        val compact = config.compactMode || isSmallSize

        val palette = resolvePalette(context, config)
        val bgBitmap = buildBackgroundBitmap(
            context = context,
            widthDp = minWidthDp,
            heightDp = minHeightDp,
            config = config,
            palette = palette,
        )
        val qrBitmap = buildQrGlyphBitmap(context, palette.onAccent)

        val views = RemoteViews(context.packageName, R.layout.widget_custom_dashboard)

        // Background & root padding
        views.setImageViewBitmap(R.id.widget_custom_bg_image, bgBitmap)
        val rootPadPx = dpToPx(context, if (compact) 9 else 12)
        views.setViewPadding(R.id.widget_custom_content, rootPadPx, rootPadPx, rootPadPx, rootPadPx)

        // Root tap -> open Dashboard
        views.setOnClickPendingIntent(
            R.id.widget_custom_root,
            buildOpenTabPendingIntent(context, MainTab.DASHBOARD, REQUEST_CODE_OPEN_DASHBOARD),
        )

        // Header styling
        views.setInt(R.id.widget_custom_accent_bar, "setColorFilter", palette.accent)
        views.setTextViewText(R.id.widget_custom_title, config.title)
        views.setTextColor(R.id.widget_custom_title, palette.textPrimary)
        views.setTextViewTextSize(
            R.id.widget_custom_title,
            TypedValue.COMPLEX_UNIT_SP,
            if (compact) 12.5f else 14f,
        )

        val updatedText = snapshot.updatedAt.ifBlank {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        }
        views.setTextViewText(R.id.widget_custom_updated, updatedText)
        views.setTextColor(R.id.widget_custom_updated, palette.textSecondary)
        views.setViewVisibility(
            R.id.widget_custom_updated,
            if (minWidthDp >= 165) View.VISIBLE else View.GONE,
        )

        // Refresh button
        views.setInt(R.id.widget_custom_refresh_btn, "setColorFilter", palette.textSecondary)
        val refreshIntent = Intent(context, CustomDashboardWidgetProvider::class.java).apply {
            action = ACTION_REFRESH_CUSTOM_WIDGET
        }
        val refreshPending = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_REFRESH,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.widget_custom_refresh_btn, refreshPending)

        // QR Quick Button
        if (config.showQrQuickButton) {
            views.setViewVisibility(R.id.widget_custom_qr_btn, View.VISIBLE)
            views.setColorStateList(
                R.id.widget_custom_qr_btn,
                "setBackgroundTintList",
                ColorStateList.valueOf(palette.accent),
            )
            views.setImageViewBitmap(R.id.widget_custom_qr_icon, qrBitmap)
            views.setTextColor(R.id.widget_custom_qr_label, palette.onAccent)
            views.setViewVisibility(
                R.id.widget_custom_qr_label,
                if (minWidthDp >= 150) View.VISIBLE else View.GONE,
            )
            val qrIntent = Intent(context, MainActivity::class.java).apply {
                action = MoskvenokQrScheduleStore.ACTION_OPEN_MOSKVENOK_QR
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val qrPending = PendingIntent.getActivity(
                context,
                REQUEST_CODE_OPEN_QR,
                qrIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_custom_qr_btn, qrPending)
        } else {
            views.setViewVisibility(R.id.widget_custom_qr_btn, View.GONE)
        }

        val cardBgTint = ColorStateList.valueOf(palette.cardSurface)
        val pillBgTint = ColorStateList.valueOf(palette.pillBg)
        val cardPadH = dpToPx(context, if (compact) 8 else 10)
        val cardPadV = dpToPx(context, if (compact) 5 else 7)

        // Module 1: Next Lesson
        if (config.showNextLesson) {
            views.setViewVisibility(R.id.widget_module_next_lesson, View.VISIBLE)
            views.setColorStateList(R.id.widget_module_next_lesson, "setBackgroundTintList", cardBgTint)
            views.setViewPadding(R.id.widget_module_next_lesson, cardPadH, cardPadV, cardPadH, cardPadV)
            views.setTextViewText(
                R.id.widget_lesson_title,
                snapshot.nextLessonTitle.ifBlank { "Нет уроков" },
            )
            views.setTextColor(R.id.widget_lesson_title, palette.textPrimary)
            views.setTextViewTextSize(
                R.id.widget_lesson_title,
                TypedValue.COMPLEX_UNIT_SP,
                if (compact) 11.5f else 13f,
            )

            val badgeText = snapshot.nextLessonBadge.trim()
            if (badgeText.isNotEmpty()) {
                views.setViewVisibility(R.id.widget_lesson_badge, View.VISIBLE)
                views.setTextViewText(R.id.widget_lesson_badge, badgeText)
                views.setColorStateList(R.id.widget_lesson_badge, "setBackgroundTintList", pillBgTint)
                views.setTextColor(R.id.widget_lesson_badge, palette.pillText)
                views.setTextViewTextSize(
                    R.id.widget_lesson_badge,
                    TypedValue.COMPLEX_UNIT_SP,
                    if (compact) 9.5f else 10f,
                )
            } else {
                views.setViewVisibility(R.id.widget_lesson_badge, View.GONE)
            }

            val subText = snapshot.nextLessonSubtitle.trim()
            if (subText.isNotEmpty()) {
                views.setViewVisibility(R.id.widget_lesson_subtitle, View.VISIBLE)
                views.setTextViewText(R.id.widget_lesson_subtitle, subText)
                val subColor = if (subText.contains("Замена", ignoreCase = true)) {
                    palette.alertText
                } else {
                    palette.textSecondary
                }
                views.setTextColor(R.id.widget_lesson_subtitle, subColor)
                views.setTextViewTextSize(
                    R.id.widget_lesson_subtitle,
                    TypedValue.COMPLEX_UNIT_SP,
                    if (compact) 10f else 11f,
                )
            } else {
                views.setViewVisibility(R.id.widget_lesson_subtitle, View.GONE)
            }

            views.setOnClickPendingIntent(
                R.id.widget_module_next_lesson,
                buildOpenTabPendingIntent(context, MainTab.SCHEDULE, REQUEST_CODE_OPEN_SCHEDULE),
            )
        } else {
            views.setViewVisibility(R.id.widget_module_next_lesson, View.GONE)
        }

        // Modules 2 & 3: GPA/HotPoints & Homework/CDZ
        val showMetricsRow = config.showGpaAndHotPoints || config.showHomeworkAndCdz
        views.setViewVisibility(R.id.widget_metrics_row, if (showMetricsRow) View.VISIBLE else View.GONE)
        views.setViewVisibility(
            R.id.widget_metrics_spacer,
            if (config.showGpaAndHotPoints && config.showHomeworkAndCdz) View.VISIBLE else View.GONE,
        )

        if (config.showGpaAndHotPoints) {
            views.setViewVisibility(R.id.widget_module_gpa, View.VISIBLE)
            views.setColorStateList(R.id.widget_module_gpa, "setBackgroundTintList", cardBgTint)
            views.setViewPadding(R.id.widget_module_gpa, cardPadH, cardPadV, cardPadH, cardPadV)
            views.setTextColor(R.id.widget_gpa_label, palette.textSecondary)
            views.setTextViewText(R.id.widget_gpa_value, snapshot.gpaText.ifBlank { "—" })
            views.setTextColor(R.id.widget_gpa_value, palette.textPrimary)
            views.setTextViewTextSize(
                R.id.widget_gpa_value,
                TypedValue.COMPLEX_UNIT_SP,
                if (compact) 13f else 15f,
            )
            val pointsLine = snapshot.hotPointsText.ifBlank { "Точек: ${snapshot.hotPointsCount}" }
            views.setTextViewText(R.id.widget_hot_points_value, pointsLine)
            val pointsColor = if (snapshot.hotPointsCount > 0) palette.alertText else palette.textSecondary
            views.setTextColor(R.id.widget_hot_points_value, pointsColor)
            views.setOnClickPendingIntent(
                R.id.widget_module_gpa,
                buildOpenTabPendingIntent(context, MainTab.MARKS, REQUEST_CODE_OPEN_MARKS),
            )
        } else {
            views.setViewVisibility(R.id.widget_module_gpa, View.GONE)
        }

        if (config.showHomeworkAndCdz) {
            views.setViewVisibility(R.id.widget_module_homework, View.VISIBLE)
            views.setColorStateList(R.id.widget_module_homework, "setBackgroundTintList", cardBgTint)
            views.setViewPadding(R.id.widget_module_homework, cardPadH, cardPadV, cardPadH, cardPadV)
            views.setTextColor(R.id.widget_hw_label, palette.textSecondary)
            views.setTextViewText(R.id.widget_hw_value, snapshot.homeworkSummary.ifBlank { "Всё выполнено" })
            views.setTextColor(R.id.widget_hw_value, palette.textPrimary)
            views.setTextViewTextSize(
                R.id.widget_hw_value,
                TypedValue.COMPLEX_UNIT_SP,
                if (compact) 11.5f else 13f,
            )
            views.setTextViewText(
                R.id.widget_hw_sub,
                snapshot.homeworkSubtitle.ifBlank { "На следующий день" },
            )
            views.setTextColor(R.id.widget_hw_sub, palette.textSecondary)
            views.setOnClickPendingIntent(
                R.id.widget_module_homework,
                buildOpenTabPendingIntent(context, MainTab.HOMEWORK, REQUEST_CODE_OPEN_HOMEWORK),
            )
        } else {
            views.setViewVisibility(R.id.widget_module_homework, View.GONE)
        }

        // Module 4: Today Meal
        if (config.showTodayMeal) {
            views.setViewVisibility(R.id.widget_module_meal, View.VISIBLE)
            views.setColorStateList(R.id.widget_module_meal, "setBackgroundTintList", cardBgTint)
            views.setViewPadding(R.id.widget_module_meal, cardPadH, cardPadV, cardPadH, cardPadV)
            views.setTextColor(R.id.widget_meal_label, palette.textSecondary)
            views.setTextViewText(
                R.id.widget_meal_value,
                snapshot.todayMealSummary.ifBlank { "Откройте «Питание» для загрузки меню" },
            )
            views.setTextColor(R.id.widget_meal_value, palette.textPrimary)
            views.setTextViewTextSize(
                R.id.widget_meal_value,
                TypedValue.COMPLEX_UNIT_SP,
                if (compact) 10.5f else 11.5f,
            )
            views.setOnClickPendingIntent(
                R.id.widget_module_meal,
                buildOpenTabPendingIntent(context, MainTab.MEALS, REQUEST_CODE_OPEN_MEALS),
            )
        } else {
            views.setViewVisibility(R.id.widget_module_meal, View.GONE)
        }

        // Module 5: Holidays Countdown
        if (config.showHolidaysCountdown) {
            views.setViewVisibility(R.id.widget_module_holidays, View.VISIBLE)
            views.setColorStateList(R.id.widget_module_holidays, "setBackgroundTintList", cardBgTint)
            views.setViewPadding(R.id.widget_module_holidays, cardPadH, cardPadV, cardPadH, cardPadV)
            views.setTextViewText(
                R.id.widget_holidays_label,
                snapshot.holidaysTitle.ifBlank { "Каникулы" },
            )
            views.setTextColor(R.id.widget_holidays_label, palette.textPrimary)
            views.setTextViewTextSize(
                R.id.widget_holidays_label,
                TypedValue.COMPLEX_UNIT_SP,
                if (compact) 10.5f else 11.5f,
            )
            views.setTextViewText(
                R.id.widget_holidays_badge,
                snapshot.holidaysBadge.ifBlank { "скоро" },
            )
            views.setColorStateList(R.id.widget_holidays_badge, "setBackgroundTintList", pillBgTint)
            views.setTextColor(R.id.widget_holidays_badge, palette.pillText)
            views.setOnClickPendingIntent(
                R.id.widget_module_holidays,
                buildOpenTabPendingIntent(context, MainTab.DASHBOARD, REQUEST_CODE_OPEN_HOLIDAYS),
            )
        } else {
            views.setViewVisibility(R.id.widget_module_holidays, View.GONE)
        }

        // Fallback hint when all content modules are turned off
        val hasAnyModule = config.showNextLesson ||
            config.showGpaAndHotPoints ||
            config.showHomeworkAndCdz ||
            config.showTodayMeal ||
            config.showHolidaysCountdown
        if (!hasAnyModule) {
            views.setViewVisibility(R.id.widget_empty_hint, View.VISIBLE)
            views.setTextColor(R.id.widget_empty_hint, palette.textSecondary)
            views.setOnClickPendingIntent(
                R.id.widget_empty_hint,
                buildOpenTabPendingIntent(context, MainTab.SETTINGS, REQUEST_CODE_OPEN_SETTINGS),
            )
        } else {
            views.setViewVisibility(R.id.widget_empty_hint, View.GONE)
        }

        appWidgetManager.updateAppWidget(appWidgetId, views)
    }

    private data class WidgetPalette(
        val accent: Int,
        val onAccent: Int,
        val textPrimary: Int,
        val textSecondary: Int,
        val cardSurface: Int,
        val pillBg: Int,
        val pillText: Int,
        val alertText: Int,
        val isDarkBackground: Boolean,
    )

    private fun resolvePalette(context: Context, config: CustomWidgetConfig): WidgetPalette {
        val accent = parseAccentColor(config.accentHex)
        val accentLum = ColorUtils.calculateLuminance(accent)
        val onAccent = if (accentLum > 0.55) Color.parseColor("#111318") else Color.WHITE
        val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        return when (config.style) {
            CustomWidgetStyle.AMOLED -> WidgetPalette(
                accent = accent,
                onAccent = onAccent,
                textPrimary = Color.parseColor("#F5F6FA"),
                textSecondary = Color.parseColor("#AEB4C2"),
                cardSurface = ColorUtils.setAlphaComponent(Color.parseColor("#1A1D24"), 215),
                pillBg = ColorUtils.setAlphaComponent(accent, 58),
                pillText = ColorUtils.blendARGB(accent, Color.WHITE, 0.58f),
                alertText = Color.parseColor("#FF8A80"),
                isDarkBackground = true,
            )

            CustomWidgetStyle.GRADIENT -> {
                val darkStart = ColorUtils.blendARGB(accent, Color.parseColor("#0D101B"), 0.52f)
                val lum = ColorUtils.calculateLuminance(ColorUtils.blendARGB(darkStart, accent, 0.5f))
                val darkBg = lum < 0.45
                WidgetPalette(
                    accent = accent,
                    onAccent = onAccent,
                    textPrimary = if (darkBg) Color.WHITE else Color.parseColor("#111318"),
                    textSecondary = if (darkBg) Color.parseColor("#DCE3F2") else Color.parseColor("#383E4C"),
                    cardSurface = if (darkBg) {
                        ColorUtils.setAlphaComponent(Color.BLACK, 62)
                    } else {
                        ColorUtils.setAlphaComponent(Color.WHITE, 96)
                    },
                    pillBg = if (darkBg) {
                        ColorUtils.setAlphaComponent(Color.WHITE, 46)
                    } else {
                        ColorUtils.setAlphaComponent(Color.BLACK, 32)
                    },
                    pillText = if (darkBg) Color.WHITE else Color.parseColor("#111318"),
                    alertText = if (darkBg) Color.parseColor("#FFD180") else Color.parseColor("#B71C1C"),
                    isDarkBackground = darkBg,
                )
            }

            CustomWidgetStyle.DYNAMIC -> {
                val dynPrimary = runCatching { context.getColor(R.color.widget_text_primary) }
                    .getOrDefault(if (systemDark) Color.WHITE else Color.parseColor("#1A1C1E"))
                val dynSecondary = runCatching { context.getColor(R.color.widget_text_secondary) }
                    .getOrDefault(if (systemDark) Color.parseColor("#C4C7C5") else Color.parseColor("#5C5F62"))
                val dynCard = runCatching { context.getColor(R.color.widget_card) }
                    .getOrDefault(if (systemDark) Color.parseColor("#24262B") else Color.parseColor("#F1F3F6"))
                WidgetPalette(
                    accent = accent,
                    onAccent = onAccent,
                    textPrimary = dynPrimary,
                    textSecondary = dynSecondary,
                    cardSurface = ColorUtils.setAlphaComponent(dynCard, 210),
                    pillBg = ColorUtils.setAlphaComponent(accent, if (systemDark) 64 else 36),
                    pillText = if (systemDark) {
                        ColorUtils.blendARGB(accent, Color.WHITE, 0.55f)
                    } else {
                        ColorUtils.blendARGB(accent, Color.BLACK, 0.28f)
                    },
                    alertText = if (systemDark) Color.parseColor("#FFAB91") else Color.parseColor("#C62828"),
                    isDarkBackground = systemDark,
                )
            }

            CustomWidgetStyle.GLASS -> WidgetPalette(
                accent = accent,
                onAccent = onAccent,
                textPrimary = if (systemDark) Color.parseColor("#F6F7FB") else Color.parseColor("#141720"),
                textSecondary = if (systemDark) Color.parseColor("#C7CDDB") else Color.parseColor("#474E5E"),
                cardSurface = if (systemDark) {
                    ColorUtils.setAlphaComponent(Color.WHITE, 26)
                } else {
                    ColorUtils.setAlphaComponent(Color.WHITE, 128)
                },
                pillBg = ColorUtils.setAlphaComponent(accent, if (systemDark) 68 else 36),
                pillText = if (systemDark) {
                    ColorUtils.blendARGB(accent, Color.WHITE, 0.6f)
                } else {
                    ColorUtils.blendARGB(accent, Color.BLACK, 0.25f)
                },
                alertText = if (systemDark) Color.parseColor("#FF8A80") else Color.parseColor("#C62828"),
                isDarkBackground = systemDark,
            )
        }
    }

    private fun buildBackgroundBitmap(
        context: Context,
        widthDp: Int,
        heightDp: Int,
        config: CustomWidgetConfig,
        palette: WidgetPalette,
    ): Bitmap {
        // Cap dimensions to keep Binder IPC payload small (< ~450 KB) while staying razor-sharp
        val scale = minOf(1.6f, 380f / widthDp.coerceAtLeast(110), 300f / heightDp.coerceAtLeast(110))
        val w = (widthDp * scale).roundToInt().coerceIn(180, 380)
        val h = (heightDp * scale).roundToInt().coerceIn(140, 300)
        val radiusPx = (config.cornerRadiusDp * scale).coerceIn(6f, minOf(w, h) * 0.45f)
        val alphaInt = ((config.opacityPercent.coerceIn(35, 100) / 100f) * 255f).roundToInt().coerceIn(85, 255)

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val rect = RectF(1f, 1f, w - 1f, h - 1f)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (1.4f * scale).coerceAtLeast(1.5f)
        }

        when (config.style) {
            CustomWidgetStyle.AMOLED -> {
                fillPaint.color = ColorUtils.setAlphaComponent(Color.BLACK, alphaInt)
                canvas.drawRoundRect(rect, radiusPx, radiusPx, fillPaint)
                strokePaint.color = ColorUtils.setAlphaComponent(palette.accent, 145)
                canvas.drawRoundRect(rect, radiusPx, radiusPx, strokePaint)
            }

            CustomWidgetStyle.GRADIENT -> {
                val c1 = ColorUtils.setAlphaComponent(
                    ColorUtils.blendARGB(palette.accent, Color.parseColor("#0C1020"), 0.56f),
                    alphaInt,
                )
                val c2 = ColorUtils.setAlphaComponent(
                    ColorUtils.blendARGB(palette.accent, Color.parseColor("#1D2338"), 0.14f),
                    alphaInt,
                )
                val c3 = ColorUtils.setAlphaComponent(
                    ColorUtils.blendARGB(palette.accent, Color.WHITE, 0.12f),
                    alphaInt,
                )
                fillPaint.shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(c1, c2, c3),
                    floatArrayOf(0f, 0.58f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRoundRect(rect, radiusPx, radiusPx, fillPaint)
                strokePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, 64)
                canvas.drawRoundRect(rect, radiusPx, radiusPx, strokePaint)
            }

            CustomWidgetStyle.DYNAMIC -> {
                val baseSurface = runCatching { context.getColor(R.color.widget_surface) }
                    .getOrDefault(if (palette.isDarkBackground) Color.parseColor("#1B1D22") else Color.parseColor("#FAF9FD"))
                fillPaint.color = ColorUtils.setAlphaComponent(baseSurface, alphaInt)
                canvas.drawRoundRect(rect, radiusPx, radiusPx, fillPaint)

                // Soft accent ambient glow in top-right corner
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        w * 0.88f, h * 0.12f, maxOf(w, h) * 0.65f,
                        ColorUtils.setAlphaComponent(palette.accent, (alphaInt * 0.24f).roundToInt()),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRoundRect(rect, radiusPx, radiusPx, glowPaint)

                strokePaint.color = ColorUtils.setAlphaComponent(
                    palette.accent,
                    if (palette.isDarkBackground) 90 else 72,
                )
                canvas.drawRoundRect(rect, radiusPx, radiusPx, strokePaint)
            }

            CustomWidgetStyle.GLASS -> {
                val base = if (palette.isDarkBackground) {
                    ColorUtils.blendARGB(Color.parseColor("#141824"), palette.accent, 0.16f)
                } else {
                    ColorUtils.blendARGB(Color.parseColor("#F4F6FB"), palette.accent, 0.08f)
                }
                val topTint = if (palette.isDarkBackground) {
                    ColorUtils.blendARGB(base, Color.WHITE, 0.09f)
                } else {
                    ColorUtils.blendARGB(base, Color.WHITE, 0.35f)
                }
                fillPaint.shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    ColorUtils.setAlphaComponent(topTint, alphaInt),
                    ColorUtils.setAlphaComponent(base, alphaInt),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRoundRect(rect, radiusPx, radiusPx, fillPaint)

                // Subtle frosted highlight stroke
                strokePaint.shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    ColorUtils.setAlphaComponent(Color.WHITE, if (palette.isDarkBackground) 105 else 185),
                    ColorUtils.setAlphaComponent(palette.accent, if (palette.isDarkBackground) 85 else 65),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRoundRect(rect, radiusPx, radiusPx, strokePaint)
            }
        }

        return bitmap
    }

    private fun buildQrGlyphBitmap(context: Context, tintColor: Int): Bitmap {
        val sizePx = (16f * context.resources.displayMetrics.density).roundToInt().coerceIn(36, 72)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tintColor
            style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.095f
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tintColor
            style = Paint.Style.FILL
        }
        val u = sizePx / 24f
        val r = u * 1.4f
        fun finder(x: Float, y: Float) {
            canvas.drawRoundRect(RectF(x * u, y * u, (x + 8f) * u, (y + 8f) * u), r, r, strokePaint)
            canvas.drawRoundRect(
                RectF((x + 2.7f) * u, (y + 2.7f) * u, (x + 5.3f) * u, (y + 5.3f) * u),
                u * 0.6f, u * 0.6f, fillPaint,
            )
        }
        finder(2f, 2f)
        finder(14f, 2f)
        finder(2f, 14f)
        canvas.drawRoundRect(RectF(14f * u, 14f * u, 17f * u, 17f * u), u * 0.6f, u * 0.6f, fillPaint)
        canvas.drawRoundRect(RectF(18.5f * u, 14f * u, 22f * u, 17f * u), u * 0.6f, u * 0.6f, fillPaint)
        canvas.drawRoundRect(RectF(14f * u, 18.5f * u, 17f * u, 22f * u), u * 0.6f, u * 0.6f, fillPaint)
        canvas.drawRoundRect(RectF(18.5f * u, 18.5f * u, 22f * u, 22f * u), u * 0.6f, u * 0.6f, fillPaint)
        return bitmap
    }

    private fun buildOpenTabPendingIntent(
        context: Context,
        tab: MainTab,
        requestCode: Int,
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(WidgetExtras.EXTRA_TARGET_TAB, tab.name)
            putExtra("open_tab", tab.name)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun dpToPx(context: Context, dp: Int): Int =
        (dp * context.resources.displayMetrics.density).roundToInt()

    companion object {
        const val PREFS_NAME = "vibe_custom_widget_data"
        private const val KEY_SNAPSHOT_JSON = "custom_widget_snapshot_v1"
        const val ACTION_REFRESH_CUSTOM_WIDGET = "ru.mesh.expressive.ACTION_REFRESH_CUSTOM_DASHBOARD_WIDGET"

        private const val REQUEST_CODE_OPEN_DASHBOARD = 610
        private const val REQUEST_CODE_OPEN_SCHEDULE = 611
        private const val REQUEST_CODE_OPEN_MARKS = 612
        private const val REQUEST_CODE_OPEN_HOMEWORK = 613
        private const val REQUEST_CODE_OPEN_MEALS = 614
        private const val REQUEST_CODE_OPEN_HOLIDAYS = 615
        private const val REQUEST_CODE_OPEN_SETTINGS = 616
        private const val REQUEST_CODE_OPEN_QR = 617
        private const val REQUEST_CODE_REFRESH = 618

        private val gson = Gson()

        fun parseAccentColor(hex: String?): Int {
            val clean = hex?.trim().orEmpty()
            return runCatching {
                if (clean.startsWith("#")) Color.parseColor(clean) else Color.parseColor("#$clean")
            }.getOrDefault(Color.parseColor("#6750A4"))
        }

        /**
         * Сохраняет готовый снимок данных в `SharedPreferences("vibe_custom_widget_data")`
         * и при [refreshWidgets] == true мгновенно обновляет все закреплённые виджеты.
         */
        fun updateSnapshot(
            context: Context?,
            snapshot: CustomWidgetSnapshot,
            refreshWidgets: Boolean = true,
        ) {
            val ctx = context?.applicationContext ?: return
            val stamped = if (snapshot.updatedAt.isBlank()) {
                snapshot.copy(updatedAt = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()))
            } else {
                snapshot
            }
            runCatching {
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_SNAPSHOT_JSON, gson.toJson(stamped))
                    .apply()
            }
            if (refreshWidgets) {
                requestUpdateAll(ctx)
            }
        }

        /**
         * Удобная перегрузка для сохранения снимка по отдельным полям.
         */
        fun updateSnapshot(
            context: Context?,
            nextLessonTitle: String = "",
            nextLessonSubtitle: String = "",
            nextLessonBadge: String = "",
            gpaText: String = "",
            hotPointsText: String = "",
            hotPointsCount: Int = 0,
            homeworkSummary: String = "",
            homeworkSubtitle: String = "",
            todayMealSummary: String = "",
            holidaysTitle: String = "",
            holidaysBadge: String = "",
            updatedAt: String = "",
            refreshWidgets: Boolean = true,
        ) {
            updateSnapshot(
                context = context,
                snapshot = CustomWidgetSnapshot(
                    nextLessonTitle = nextLessonTitle,
                    nextLessonSubtitle = nextLessonSubtitle,
                    nextLessonBadge = nextLessonBadge,
                    gpaText = gpaText,
                    hotPointsText = hotPointsText,
                    hotPointsCount = hotPointsCount,
                    homeworkSummary = homeworkSummary,
                    homeworkSubtitle = homeworkSubtitle,
                    todayMealSummary = todayMealSummary,
                    holidaysTitle = holidaysTitle,
                    holidaysBadge = holidaysBadge,
                    updatedAt = updatedAt,
                ),
                refreshWidgets = refreshWidgets,
            )
        }

        /**
         * Читает последний явно сохранённый снимок из `SharedPreferences("vibe_custom_widget_data")`.
         */
        fun readSavedSnapshot(context: Context?): CustomWidgetSnapshot? {
            val ctx = context?.applicationContext ?: return null
            val raw = runCatching {
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_SNAPSHOT_JSON, null)
            }.getOrNull() ?: return null
            return runCatching {
                gson.fromJson(raw, CustomWidgetSnapshot::class.java)
            }.getOrNull()
        }

        /**
         * Возвращает актуальный снимок для рендера виджета и превью в Widget Studio:
         * объединяет сохранённый снимок из `vibe_custom_widget_data` с живым fallback
         * из кэша [SessionManager] / [WidgetStateReader] / [MealsCycleStore].
         */
        fun loadEffectiveSnapshot(context: Context): CustomWidgetSnapshot {
            val saved = readSavedSnapshot(context)
            val live = runCatching { buildFallbackSnapshot(context) }.getOrNull()
            if (saved == null && live == null) return CustomWidgetSnapshot()
            if (saved == null) return live!!
            if (live == null) return saved
            return CustomWidgetSnapshot(
                nextLessonTitle = saved.nextLessonTitle.ifBlank { live.nextLessonTitle },
                nextLessonSubtitle = saved.nextLessonSubtitle.ifBlank { live.nextLessonSubtitle },
                nextLessonBadge = saved.nextLessonBadge.ifBlank { live.nextLessonBadge },
                gpaText = saved.gpaText.ifBlank { live.gpaText },
                hotPointsText = saved.hotPointsText.ifBlank { live.hotPointsText },
                hotPointsCount = if (saved.hotPointsText.isNotBlank()) saved.hotPointsCount else live.hotPointsCount,
                homeworkSummary = saved.homeworkSummary.ifBlank { live.homeworkSummary },
                homeworkSubtitle = saved.homeworkSubtitle.ifBlank { live.homeworkSubtitle },
                todayMealSummary = saved.todayMealSummary.ifBlank { live.todayMealSummary },
                holidaysTitle = saved.holidaysTitle.ifBlank { live.holidaysTitle },
                holidaysBadge = saved.holidaysBadge.ifBlank { live.holidaysBadge },
                updatedAt = saved.updatedAt.ifBlank { live.updatedAt },
            )
        }

        private fun buildFallbackSnapshot(context: Context): CustomWidgetSnapshot {
            val appCtx = context.applicationContext
            val session = SessionManager(appCtx)
            val compactLesson = NextLessonCompactWidgetProvider.computeCompactSnapshot(
                todayLessons = session.cachedScheduleToday.orEmpty(),
                tomorrowLessons = session.cachedScheduleTomorrow.orEmpty(),
                weekSchedule = session.cachedWeekSchedule.orEmpty(),
            )
            val ws = WidgetStateReader.read(appCtx)

            val gpaStr = if (ws.gpa > 0.0) {
                String.format(Locale.US, "%.2f", ws.gpa)
            } else {
                "—"
            }
            val hotPointsCount = ws.activePointsCount
            val hotPointsStr = if (hotPointsCount > 0) {
                "Точек: $hotPointsCount"
            } else {
                "Долгов нет"
            }

            val hwSummary = when {
                ws.tomorrowPendingCount == 0 && ws.digitalTestCount == 0 -> "Всё готово"
                ws.digitalTestCount > 0 -> "ДЗ: ${ws.tomorrowPendingCount} · ЦДЗ: ${ws.digitalTestCount}"
                else -> "ДЗ: ${ws.tomorrowPendingCount}"
            }
            val hwSub = ws.tomorrowDayTitle.replaceFirstChar { it.uppercase() }

            val todayIso = runCatching { LocalDate.now().toString() }.getOrElse {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            }
            val advSettings = runCatching { VibeAdvancedSettingsStore.load(appCtx) }
                .getOrDefault(VibeAdvancedSettingsStore.current())
            val todayActiveLessons = (session.cachedWeekSchedule?.get(todayIso)?.takeIf { it.isNotEmpty() }
                ?: session.cachedScheduleToday.orEmpty())
                .filter { !it.isCanceled && it.startTime.isNotBlank() && it.endTime.isNotBlank() }
                .sortedBy { it.startTime }
            val nowSec = runCatching { LocalTime.now().toSecondOfDay() }.getOrDefault(-1)
            val currentIdx = if (nowSec >= 0) {
                todayActiveLessons.indexOfFirst { l ->
                    val s = runCatching { LocalTime.parse(l.startTime.trim().take(5)).toSecondOfDay() }.getOrNull() ?: return@indexOfFirst false
                    val e = runCatching { LocalTime.parse(l.endTime.trim().take(5)).toSecondOfDay() }.getOrNull() ?: return@indexOfFirst false
                    nowSec in s until e
                }
            } else -1
            val upcomingAfterCurrent = when {
                currentIdx >= 0 -> todayActiveLessons.getOrNull(currentIdx + 1)
                nowSec >= 0 -> todayActiveLessons.firstOrNull { l ->
                    val s = runCatching { LocalTime.parse(l.startTime.trim().take(5)).toSecondOfDay() }.getOrNull() ?: return@firstOrNull false
                    s > nowSec
                }
                else -> null
            }
            val nextRoomClean = upcomingAfterCurrent?.room?.trim()?.takeIf { it.isNotBlank() && it != "—" }.orEmpty()
            val nextIsReplaced = upcomingAfterCurrent != null &&
                ScheduleChangeDetector.shouldShowReplacementBadgeInUi(upcomingAfterCurrent, advSettings)
            val enrichedLessonSubtitle = buildString {
                append(compactLesson.roomText.trim())
                if (currentIdx >= 0 && nextRoomClean.isNotBlank() && !contains(nextRoomClean, ignoreCase = true)) {
                    if (isNotEmpty()) append(" · ")
                    append("далее каб. $nextRoomClean")
                } else if (currentIdx < 0 && nextRoomClean.isNotBlank() && isEmpty()) {
                    append("Каб. $nextRoomClean")
                }
                if (nextIsReplaced && !contains("Замена", ignoreCase = true)) {
                    if (isNotEmpty()) append(" · ")
                    append("Замена!")
                }
            }
            val historyMenu = runCatching { MealsCycleStore.loadHistory(appCtx)[todayIso] }.getOrNull()
            val dishes = buildList {
                historyMenu?.breakfast?.take(2)?.let { addAll(it) }
                historyMenu?.lunch?.take(2)?.let { addAll(it) }
            }.filter { it.isNotBlank() }.distinct()
            val mealSummary = when {
                dishes.isNotEmpty() -> dishes.joinToString(", ")
                ws.mealsBalance != null && !ws.hideBalance -> {
                    val bal = ws.mealsBalance.clientBalanceRub
                    String.format(Locale.US, "Баланс карты: %.0f ₽", bal)
                }
                else -> "Откройте «Питание» для меню"
            }

            val vac = ws.upcomingVacation
            val holidaysTitle = vac?.title?.ifBlank { "Каникулы" } ?: "Каникулы"
            val vacDays = vac?.daysUntilStart ?: 0
            val holidaysBadge = when {
                vac == null -> "нет данных"
                vac.isCurrent -> "идут сейчас!"
                vacDays > 0 -> "$vacDays дн."
                else -> "скоро"
            }

            return CustomWidgetSnapshot(
                nextLessonTitle = compactLesson.subject,
                nextLessonSubtitle = enrichedLessonSubtitle,
                nextLessonBadge = compactLesson.countdownText,
                gpaText = gpaStr,
                hotPointsText = hotPointsStr,
                hotPointsCount = hotPointsCount,
                homeworkSummary = hwSummary,
                homeworkSubtitle = hwSub,
                todayMealSummary = mealSummary,
                holidaysTitle = holidaysTitle,
                holidaysBadge = holidaysBadge,
                updatedAt = ws.updatedAtTime,
            )
        }

        /**
         * Немедленно перерисовывает все закреплённые экземпляры кастомного виджета.
         */
        fun requestUpdateAll(context: Context?) {
            val ctx = context?.applicationContext ?: return
            runCatching {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, CustomDashboardWidgetProvider::class.java))
                if (ids.isNotEmpty()) {
                    CustomDashboardWidgetProvider().onUpdate(ctx, mgr, ids)
                }
            }
        }

        /**
         * Возвращает число закреплённых на рабочем столе экземпляров кастомного виджета.
         */
        fun pinnedCount(context: Context?): Int {
            val ctx = context?.applicationContext ?: return 0
            return runCatching {
                val mgr = AppWidgetManager.getInstance(ctx)
                mgr.getAppWidgetIds(ComponentName(ctx, CustomDashboardWidgetProvider::class.java)).size
            }.getOrDefault(0)
        }
    }
}
