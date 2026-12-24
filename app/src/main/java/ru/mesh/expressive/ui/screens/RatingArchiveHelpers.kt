package ru.mesh.expressive.ui.screens

import java.time.LocalDate
import java.util.Locale

/**
 * Чистые JVM-хелперы «Архива рейтингов»: шаги по сохранённым датам, группировка по месяцам,
 * сравнение исторического места/среднего с сегодняшним. Не зависят от Android/Compose.
 */

/** Строгий разбор YYYY-MM-DD (первые 10 символов); null, если дата некорректна. */
fun parseArchiveIsoDate(raw: String?): LocalDate? {
    val s = raw?.trim()?.take(10).orEmpty()
    if (s.length != 10) return null
    return try {
        LocalDate.parse(s)
    } catch (_: Exception) {
        null
    }
}

/**
 * Сохранённые даты: только корректные ISO, без дублей, без будущих и без «сегодня»
 * (сегодня = live-режим), новые первыми.
 */
fun sortArchiveDatesDescending(dates: Collection<String>, todayIso: String): List<String> {
    val today = parseArchiveIsoDate(todayIso)
    return dates.asSequence()
        .mapNotNull { parseArchiveIsoDate(it) }
        .filter { today == null || it.isBefore(today) }
        .distinct()
        .sortedDescending()
        .map { it.toString() }
        .toList()
}

/**
 * Предыдущая сохранённая дата строго раньше [currentIso]. Если [currentIso] == null (live),
 * берётся последняя сохранённая дата раньше [todayIso].
 */
fun prevAvailableDate(dates: Collection<String>, currentIso: String?, todayIso: String): String? {
    val sorted = sortArchiveDatesDescending(dates, todayIso)
    val current = parseArchiveIsoDate(currentIso)?.toString()
    return if (current == null) sorted.firstOrNull() else sorted.firstOrNull { it < current }
}

/**
 * Следующая сохранённая дата строго позже [currentIso] (и раньше сегодня).
 * null = следующего среза нет, т.е. шаг «вправо» возвращает в live («Сегодня»);
 * в live-режиме ([currentIso] == null) тоже null.
 */
fun nextAvailableDate(dates: Collection<String>, currentIso: String?, todayIso: String): String? {
    val current = parseArchiveIsoDate(currentIso)?.toString() ?: return null
    return sortArchiveDatesDescending(dates, todayIso)
        .filter { it > current }
        .minOrNull()
}

/** Ограничивает дату диапазоном [startIso]..[todayIso]. */
fun clampArchiveDate(dateIso: String, startIso: String, todayIso: String): String {
    val d = parseArchiveIsoDate(dateIso) ?: return todayIso
    val start = parseArchiveIsoDate(startIso)
    val today = parseArchiveIsoDate(todayIso)
    return when {
        start != null && d.isBefore(start) -> start.toString()
        today != null && d.isAfter(today) -> today.toString()
        else -> d.toString()
    }
}

/** Начало учебного года (1 сентября) для даты [todayIso]. */
fun academicYearStartIso(todayIso: String): String {
    val today = parseArchiveIsoDate(todayIso) ?: return todayIso
    val year = if (today.monthValue >= 9) today.year else today.year - 1
    return "$year-09-01"
}

data class ArchiveMonthGroup(val monthKey: String, val title: String, val dates: List<String>)

private val RU_MONTHS_SHORT = listOf(
    "янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек"
)
private val RU_MONTHS_NOMINATIVE = listOf(
    "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
    "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь"
)

/** «17 дек 2026». */
fun formatArchiveDateRu(dateIso: String): String {
    val d = parseArchiveIsoDate(dateIso) ?: return dateIso
    return "${d.dayOfMonth} ${RU_MONTHS_SHORT[d.monthValue - 1]} ${d.year}"
}

/** «17.12.2026». */
fun formatArchiveDateDots(dateIso: String): String {
    val d = parseArchiveIsoDate(dateIso) ?: return dateIso
    return String.format(Locale.US, "%02d.%02d.%04d", d.dayOfMonth, d.monthValue, d.year)
}

/** «Декабрь 2026». */
fun formatArchiveMonthTitle(monthKey: String): String {
    val d = parseArchiveIsoDate("$monthKey-01") ?: return monthKey
    return "${RU_MONTHS_NOMINATIVE[d.monthValue - 1]} ${d.year}"
}

/** Группы по месяцам, новые месяцы и новые даты первыми. */
fun groupArchiveDatesByMonth(dates: Collection<String>, todayIso: String): List<ArchiveMonthGroup> =
    sortArchiveDatesDescending(dates, todayIso)
        .groupBy { it.substring(0, 7) }
        .map { (key, list) -> ArchiveMonthGroup(key, formatArchiveMonthTitle(key), list) }

/**
 * Контрольная точка конца месяца: последний календарный день месяца
 * либо последняя сохранённая дата месяца, если месяц уже завершился.
 */
fun isEndOfMonthCheckpoint(dateIso: String, allDates: Collection<String>, todayIso: String): Boolean {
    val d = parseArchiveIsoDate(dateIso) ?: return false
    if (d.dayOfMonth == d.lengthOfMonth()) return true
    val today = parseArchiveIsoDate(todayIso) ?: return false
    val monthFinished = today.year > d.year || (today.year == d.year && today.monthValue > d.monthValue)
    if (!monthFinished) return false
    val key = d.toString().substring(0, 7)
    val lastInMonth = sortArchiveDatesDescending(allDates, todayIso).firstOrNull { it.startsWith(key) }
    return lastInMonth == d.toString()
}

/** Дата (UTC-полночь) -> millis для Material3 DatePicker. */
fun archiveIsoToUtcMillis(dateIso: String): Long? =
    parseArchiveIsoDate(dateIso)?.toEpochDay()?.times(86_400_000L)

/** millis (UTC) из Material3 DatePicker -> YYYY-MM-DD. */
fun archiveUtcMillisToIso(millis: Long): String =
    LocalDate.ofEpochDay(Math.floorDiv(millis, 86_400_000L)).toString()

/** Точка рейтинга одного ученика на дату (место и средний балл). */
data class ArchiveRankPoint(val rank: Int, val average: Double)

/**
 * Сравнение «тогда» и «сейчас».
 * [rankDelta] > 0 — ученик с тех пор поднялся (место стало меньше числом);
 * [averageDelta] = сейчас − тогда.
 */
data class ArchiveVsCurrentDiff(
    val archiveRank: Int,
    val currentRank: Int,
    val rankDelta: Int,
    val archiveAverage: Double,
    val currentAverage: Double,
    val averageDelta: Double,
) {
    val rankLabel: String
        get() = when {
            currentRank <= 0 -> "сейчас —"
            rankDelta > 0 -> "сейчас #$currentRank (+$rankDelta)"
            rankDelta < 0 -> "сейчас #$currentRank ($rankDelta)"
            else -> "сейчас #$currentRank (=)"
        }

    val averageLabel: String
        get() = "${String.format(Locale.US, "%.2f", archiveAverage)} → ${String.format(Locale.US, "%.2f", currentAverage)}"
}

/** null, если сегодня ученика нет в списке или нет валидного среднего с одной из сторон. */
fun computeArchiveVsCurrentDiff(archive: ArchiveRankPoint?, current: ArchiveRankPoint?): ArchiveVsCurrentDiff? {
    if (archive == null || current == null) return null
    if (!archive.average.isFinite() || !current.average.isFinite()) return null
    if (archive.average <= 0.0 || current.average <= 0.0) return null
    val rankDelta = if (archive.rank > 0 && current.rank > 0) archive.rank - current.rank else 0
    return ArchiveVsCurrentDiff(
        archiveRank = archive.rank,
        currentRank = current.rank,
        rankDelta = rankDelta,
        archiveAverage = archive.average,
        currentAverage = current.average,
        averageDelta = current.average - archive.average,
    )
}
