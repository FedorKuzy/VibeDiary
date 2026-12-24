package ru.mesh.expressive.util

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.RoundingLimits
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.ui.viewmodel.MainTab
import ru.mesh.expressive.ui.widgets.WidgetExtras
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

data class DetectedMarkDelta(
    val markKey: String,
    val subject: String,
    val markDisplay: String,
    val weight: Double,
    val isPoint: Boolean,
    val preSubjectAvg: Double,
    val postSubjectAvg: Double,
    val subjectAvgDelta: Double,
    val postProjectedGrade: Int,
    val overallGpaBefore: Double,
    val overallGpaAfter: Double,
    val overallGpaDelta: Double,
    val commentSnippet: String?,
    val title: String,
    val formattedSummary: String,
    val notificationBody: String,
    val isSoftenedByAntiStress: Boolean
)

data class MarkDeltaDetectionResult(
    val deltas: List<DetectedMarkDelta>,
    val updatedSeenMarkIds: Set<String>,
    val updatedSubjectAverages: Map<String, Double>,
    val overallGpaBefore: Double,
    val overallGpaAfter: Double,
    val overallGpaDelta: Double
)

/**
 * Pure diff + formatting engine for instant grade push notifications with exact pre/post subject average,
 * weight badge, teacher comment snippet, overall GPA delta, and anti-stress softening.
 */
object MarkDeltaNotificationHelper {

    private const val PREFS_NAME = "mark_delta_snapshot_v1"
    private const val KEY_INITIALIZED = "initialized"
    private const val KEY_SEEN_IDS = "seen_mark_ids"
    private const val KEY_SUBJECT_AVGS = "subject_averages_json"
    private const val CHANNEL_UPDATES = "marks_updates"
    private const val CHANNEL_ALERTS = "marks_alerts"
    private const val GROUP_KEY_DELTAS = "ru.mesh.expressive.MARK_DELTAS"
    private val gson = Gson()

    fun stableMarkKey(subjectName: String, mark: MarkItem): String {
        return if (mark.id.isNotBlank()) {
            "id:${mark.id}"
        } else {
            "k:${subjectName}|${mark.date}|${mark.rawValue}|${mark.weight}|${mark.controlFormName.orEmpty()}|${mark.topic}"
        }
    }

    fun detectAndFormatMarkDeltas(
        currentSummaries: List<SubjectSummary>,
        seenMarkIds: Set<String>,
        previousSubjectAverages: Map<String, Double>,
        showWeightedGpa: Boolean,
        limits: RoundingLimits = RoundingLimits(),
        isAntiStressMode: Boolean = false,
        isInitialBaseline: Boolean = false
    ): MarkDeltaDetectionResult {
        val allCurrentIds = linkedSetOf<String>()
        val currentAvgs = linkedMapOf<String, Double>()

        for (subj in currentSummaries) {
            val avg = subj.getEffectiveAverage(showWeightedGpa)
            if (avg > 0.0) {
                currentAvgs[subj.subject] = avg
            }
            for (mark in subj.marks) {
                allCurrentIds += stableMarkKey(subj.subject, mark)
            }
        }

        val overallGpaAfter = currentAvgs.values.filter { it > 0.0 }
            .let { if (it.isEmpty()) 0.0 else it.average() }

        val preSubjectAvgsComputed = linkedMapOf<String, Double>()
        for (subj in currentSummaries) {
            val persistedPrev = previousSubjectAverages[subj.subject]?.takeIf { it > 0.0 }
            if (persistedPrev != null) {
                preSubjectAvgsComputed[subj.subject] = persistedPrev
            } else {
                val knownMarks = subj.marks.filter { stableMarkKey(subj.subject, it) in seenMarkIds }
                val knownAvg = SubjectSummary.computeMarksAverage(knownMarks, showWeightedGpa, fallback = 0.0)
                if (knownAvg > 0.0) {
                    preSubjectAvgsComputed[subj.subject] = knownAvg
                }
            }
        }

        val overallGpaBefore = preSubjectAvgsComputed.values.filter { it > 0.0 }
            .let { if (it.isEmpty()) 0.0 else it.average() }
        val overallGpaDelta = if (overallGpaBefore > 0.0 && overallGpaAfter > 0.0) {
            overallGpaAfter - overallGpaBefore
        } else 0.0

        if (isInitialBaseline || currentSummaries.isEmpty()) {
            return MarkDeltaDetectionResult(
                deltas = emptyList(),
                updatedSeenMarkIds = seenMarkIds + allCurrentIds,
                updatedSubjectAverages = currentAvgs,
                overallGpaBefore = overallGpaAfter,
                overallGpaAfter = overallGpaAfter,
                overallGpaDelta = 0.0
            )
        }

        val detected = mutableListOf<DetectedMarkDelta>()

        for (subj in currentSummaries) {
            val oldMarks = subj.marks.filter { stableMarkKey(subj.subject, it) in seenMarkIds }
            val newMarks = subj.marks.filter { stableMarkKey(subj.subject, it) !in seenMarkIds }
            if (newMarks.isEmpty()) continue

            val knownPrevAvg = preSubjectAvgsComputed[subj.subject] ?: 0.0
            val subjectPostAvg = subj.getEffectiveAverage(showWeightedGpa)

            // When multiple new marks arrive together, compute step-by-step pre/post if oldMarks are available
            val runningMarks = oldMarks.toMutableList()
            var stepPrevAvg = knownPrevAvg

            newMarks.forEachIndexed { idx, mark ->
                val markKey = stableMarkKey(subj.subject, mark)
                runningMarks += mark
                val isLast = idx == newMarks.lastIndex
                val stepPostAvg = if (isLast && subjectPostAvg > 0.0) {
                    subjectPostAvg
                } else {
                    SubjectSummary.computeMarksAverage(
                        runningMarks,
                        showWeightedGpa,
                        fallback = subjectPostAvg
                    ).takeIf { it > 0.0 } ?: subjectPostAvg
                }

                val isPoint = mark.isPoint || !mark.pointDate.isNullOrBlank() ||
                    mark.rawValue.endsWith(".") || mark.rawValue == "."
                val markDisplay = mark.rawValue.ifBlank {
                    if (mark.value in 2..5) mark.value.toString() else "?"
                }
                val weightSuffix = formatWeightSuffix(mark.weight, showWeightedGpa)
                val delta = if (stepPrevAvg > 0.0 && stepPostAvg > 0.0) stepPostAvg - stepPrevAvg else 0.0
                val isDrop = delta < -0.005 || (!isPoint && mark.effectiveValue in 2..3)
                val soften = isAntiStressMode && isDrop

                val formattedSummary = formatDeltaSummaryLine(
                    subject = subj.subject,
                    markDisplay = markDisplay,
                    weightSuffix = weightSuffix,
                    preAvg = stepPrevAvg,
                    postAvg = stepPostAvg,
                    delta = delta,
                    soften = soften
                )

                val commentSnippet = mark.comment?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
                    if (raw.length > 80) raw.take(77).trimEnd() + "..." else raw
                }

                val detailLines = mutableListOf(formattedSummary)
                if (commentSnippet != null) {
                    detailLines += commentSnippet
                }
                if (abs(overallGpaDelta) >= 0.005) {
                    val gpaBeforeStr = formatTwoDecimals(overallGpaBefore)
                    val gpaAfterStr = formatTwoDecimals(overallGpaAfter)
                    if (isAntiStressMode && overallGpaDelta < 0.0) {
                        detailLines += "Общий балл: $gpaAfterStr"
                    } else {
                        val sign = if (overallGpaDelta >= 0.0) "+" else ""
                        detailLines += "Общий балл: $gpaBeforeStr → $gpaAfterStr ($sign${formatTwoDecimals(overallGpaDelta)})"
                    }
                }
                if (!isPoint && !soften) {
                    val (weightedSum, totalWeight) = MarkWhatIfCalculator.computeWeightedSumAndTotalWeight(
                        marks = runningMarks,
                        showWeighted = showWeightedGpa,
                        fallbackAverage = stepPostAvg
                    )
                    val whatIfLine = MarkWhatIfCalculator.formatWhatIfGpaNotificationLine(
                        currentWeightedSum = weightedSum,
                        currentTotalWeight = totalWeight
                    )
                    if (whatIfLine.isNotBlank()) {
                        detailLines += whatIfLine
                    }
                }

                val title = when {
                    soften -> "Обновление оценок: ${subj.subject}"
                    isPoint -> "${subj.subject}: точка $markDisplay$weightSuffix"
                    else -> "${subj.subject}: новая оценка $markDisplay$weightSuffix"
                }

                detected += DetectedMarkDelta(
                    markKey = markKey,
                    subject = subj.subject,
                    markDisplay = markDisplay,
                    weight = mark.weight,
                    isPoint = isPoint,
                    preSubjectAvg = stepPrevAvg,
                    postSubjectAvg = stepPostAvg,
                    subjectAvgDelta = delta,
                    postProjectedGrade = limits.resolveFinalMark(stepPostAvg),
                    overallGpaBefore = overallGpaBefore,
                    overallGpaAfter = overallGpaAfter,
                    overallGpaDelta = overallGpaDelta,
                    commentSnippet = commentSnippet,
                    title = title,
                    formattedSummary = formattedSummary,
                    notificationBody = detailLines.joinToString("\n"),
                    isSoftenedByAntiStress = soften
                )

                if (stepPostAvg > 0.0) {
                    stepPrevAvg = stepPostAvg
                }
            }
        }

        return MarkDeltaDetectionResult(
            deltas = detected,
            updatedSeenMarkIds = seenMarkIds + allCurrentIds,
            updatedSubjectAverages = currentAvgs,
            overallGpaBefore = overallGpaBefore,
            overallGpaAfter = overallGpaAfter,
            overallGpaDelta = overallGpaDelta
        )
    }

    fun notifyNewMarkDeltas(
        context: Context,
        sessionManager: SessionManager,
        summaries: List<SubjectSummary>,
        showWeightedGpa: Boolean,
        limits: RoundingLimits
    ): List<DetectedMarkDelta> {
        if (summaries.isEmpty()) return emptyList()

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val isInitialized = prefs.getBoolean(KEY_INITIALIZED, false)
        val seenIds = prefs.getStringSet(KEY_SEEN_IDS, emptySet()).orEmpty()
        val prevAvgs = parseAveragesJson(prefs.getString(KEY_SUBJECT_AVGS, null))

        val result = detectAndFormatMarkDeltas(
            currentSummaries = summaries,
            seenMarkIds = seenIds,
            previousSubjectAverages = prevAvgs,
            showWeightedGpa = showWeightedGpa,
            limits = limits,
            isAntiStressMode = sessionManager.antiStressMode,
            isInitialBaseline = !isInitialized
        )

        prefs.edit()
            .putBoolean(KEY_INITIALIZED, true)
            .putStringSet(KEY_SEEN_IDS, result.updatedSeenMarkIds)
            .putString(KEY_SUBJECT_AVGS, gson.toJson(result.updatedSubjectAverages))
            .apply()

        if (result.deltas.isEmpty()) return emptyList()
        if (!sessionManager.marksNotifyEnabled) return result.deltas
        if (!MarksNotificationManager.hasNotificationPermission(context)) return result.deltas
        if (isQuietHours(sessionManager)) return result.deltas

        MarksNotificationManager.ensureChannels(context)
        val nm = NotificationManagerCompat.from(context)
        val openMarksIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(WidgetExtras.EXTRA_TARGET_TAB, MainTab.MARKS.name)
            putExtra("open_tab", MainTab.MARKS.name)
        }
        val contentPi = PendingIntent.getActivity(
            context,
            4420,
            openMarksIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val visibleDeltas = result.deltas.take(6)
        visibleDeltas.forEach { delta ->
            val channel = if (delta.isPoint || delta.isSoftenedByAntiStress) {
                CHANNEL_ALERTS
            } else {
                CHANNEL_UPDATES
            }
            val priority = if (delta.isSoftenedByAntiStress || delta.isPoint) {
                NotificationCompat.PRIORITY_DEFAULT
            } else {
                NotificationCompat.PRIORITY_HIGH
            }
            val notif = NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification_small)
                .setContentTitle(delta.title)
                .setContentText(delta.formattedSummary)
                .setStyle(NotificationCompat.BigTextStyle().bigText(delta.notificationBody))
                .setPriority(priority)
                .setGroup(GROUP_KEY_DELTAS)
                .setAutoCancel(true)
                .setContentIntent(contentPi)
                .build()
            try {
                val stableId = 7200 + abs(delta.markKey.hashCode() % 10000)
                nm.notify(stableId, notif)
            } catch (_: SecurityException) {
            }
        }

        if (visibleDeltas.size > 1) {
            val inbox = NotificationCompat.InboxStyle()
            visibleDeltas.forEach { inbox.addLine(it.formattedSummary) }
            val summaryNotif = NotificationCompat.Builder(context, CHANNEL_UPDATES)
                .setSmallIcon(R.drawable.ic_notification_small)
                .setContentTitle("Новые оценки (${visibleDeltas.size})")
                .setContentText(visibleDeltas.first().formattedSummary)
                .setStyle(inbox)
                .setGroup(GROUP_KEY_DELTAS)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .setContentIntent(contentPi)
                .build()
            try {
                nm.notify(7199, summaryNotif)
            } catch (_: SecurityException) {
            }
        }

        return result.deltas
    }

    private fun formatWeightSuffix(weight: Double, showWeightedGpa: Boolean): String {
        if (!showWeightedGpa || abs(weight - 1.0) <= 0.01) return ""
        val formatted = if (abs(weight - weight.toInt().toDouble()) <= 0.01) {
            weight.toInt().toString()
        } else {
            String.format(Locale.US, "%.1f", weight)
        }
        return " (×$formatted)"
    }

    private fun formatDeltaSummaryLine(
        subject: String,
        markDisplay: String,
        weightSuffix: String,
        preAvg: Double,
        postAvg: Double,
        delta: Double,
        soften: Boolean
    ): String {
        if (soften) {
            val avgText = if (postAvg > 0.0) " · текущий балл ${formatTwoDecimals(postAvg)}" else ""
            return "$subject: $markDisplay$weightSuffix$avgText"
        }
        return when {
            preAvg > 0.0 && postAvg > 0.0 -> {
                val sign = if (delta >= 0.0) "+" else ""
                val deltaText = "$sign${formatTwoDecimals(delta)}"
                "$subject: $markDisplay$weightSuffix · ${formatTwoDecimals(preAvg)} → ${formatTwoDecimals(postAvg)} ($deltaText)"
            }
            postAvg > 0.0 -> {
                "$subject: $markDisplay$weightSuffix · ${formatTwoDecimals(postAvg)}"
            }
            else -> {
                "$subject: $markDisplay$weightSuffix"
            }
        }
    }

    private fun formatTwoDecimals(value: Double): String =
        String.format(Locale.US, "%.2f", value)

    private fun parseAveragesJson(raw: String?): Map<String, Double> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val type = object : TypeToken<Map<String, Double>>() {}.type
            gson.fromJson<Map<String, Double>>(raw, type).orEmpty()
        }.getOrDefault(emptyMap())
    }

    private fun isQuietHours(sessionManager: SessionManager): Boolean {
        if (!sessionManager.marksNotifyQuietHours) return false
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return hour >= 22 || hour < 8
    }
}
