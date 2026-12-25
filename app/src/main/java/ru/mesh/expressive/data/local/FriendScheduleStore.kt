package ru.mesh.expressive.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import ru.mesh.expressive.data.model.LessonScheduleItem
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.Base64
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class FriendLessonEntry(
    val id: String = UUID.randomUUID().toString().take(8),
    val dayOfWeek: Int, // 1 = Mon .. 6 = Sat (ISO)
    val startTime: String, // "08:30"
    val endTime: String,   // "09:15"
    val subject: String,
    val room: String = "",
    val teacher: String = ""
)

data class FriendScheduleProfile(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val note: String = "",
    val lessons: List<FriendLessonEntry> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class SharedFreeWindow(
    val startTime: String,
    val endTime: String,
    val durationMinutes: Int,
    val label: String
)

data class DayScheduleComparison(
    val dayOfWeek: Int,
    val myBusySlots: List<Pair<Int, Int>>,
    val friendBusySlots: List<Pair<Int, Int>>,
    val sharedFreeWindows: List<SharedFreeWindow>,
    val matchingSubjects: List<String>,
    val bothFinishAt: String?
)

object FriendScheduleStore {
    private const val PREFS = "vibe_friend_schedules_prefs"
    private const val KEY_JSON = "friends_json"
    private const val SHARE_PREFIX = "VIBE_SCHED_V1:"

    private val _friends = MutableStateFlow<List<FriendScheduleProfile>>(emptyList())
    val friends: StateFlow<List<FriendScheduleProfile>> = _friends.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val raw = context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_JSON, null)
            _friends.value = if (raw.isNullOrBlank()) emptyList() else decodeProfilesJson(raw)
            loaded = true
        }
    }

    private fun save(context: Context, list: List<FriendScheduleProfile>) {
        _friends.value = list
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, encodeProfilesJson(list))
            .apply()
    }

    fun upsertFriend(context: Context, profile: FriendScheduleProfile) {
        load(context)
        val clean = profile.copy(
            name = profile.name.trim().ifBlank { "Друг" },
            updatedAtMs = System.currentTimeMillis()
        )
        val current = _friends.value.toMutableList()
        val idx = current.indexOfFirst { it.id == clean.id }
        if (idx >= 0) current[idx] = clean else current.add(clean)
        save(context, current)
    }

    fun deleteFriend(context: Context, friendId: String) {
        load(context)
        save(context, _friends.value.filterNot { it.id == friendId })
    }

    fun upsertLesson(context: Context, friendId: String, lesson: FriendLessonEntry) {
        load(context)
        val target = _friends.value.firstOrNull { it.id == friendId } ?: return
        val updatedLessons = target.lessons.toMutableList()
        val idx = updatedLessons.indexOfFirst { it.id == lesson.id }
        val clean = lesson.copy(
            dayOfWeek = lesson.dayOfWeek.coerceIn(1, 7),
            startTime = normalizeHm(lesson.startTime),
            endTime = normalizeHm(lesson.endTime),
            subject = lesson.subject.trim().ifBlank { "Урок" },
            room = lesson.room.trim(),
            teacher = lesson.teacher.trim()
        )
        if (idx >= 0) updatedLessons[idx] = clean else updatedLessons.add(clean)
        val sorted = updatedLessons.sortedWith(compareBy({ it.dayOfWeek }, { it.startTime }, { it.subject }))
        upsertFriend(context, target.copy(lessons = sorted))
    }

    fun deleteLesson(context: Context, friendId: String, lessonId: String) {
        load(context)
        val target = _friends.value.firstOrNull { it.id == friendId } ?: return
        upsertFriend(context, target.copy(lessons = target.lessons.filterNot { it.id == lessonId }))
    }

    fun createProfileFromMySchedule(
        name: String,
        weekSchedule: Map<String, List<LessonScheduleItem>>
    ): FriendScheduleProfile {
        val entries = mutableListOf<FriendLessonEntry>()
        val seen = hashSetOf<String>()
        weekSchedule.entries.sortedBy { it.key }.forEach { (dateKey, lessons) ->
            val dow = runCatching { LocalDate.parse(dateKey.take(10)).dayOfWeek.value }.getOrNull() ?: return@forEach
            if (dow > 6) return@forEach
            lessons.filter { !it.isCanceled && it.subject.isNotBlank() }.forEach { l ->
                val s = normalizeHm(l.startTime)
                val e = normalizeHm(l.endTime)
                val dedup = "$dow|$s|$e|${l.subject.trim().lowercase()}"
                if (seen.add(dedup)) {
                    entries.add(
                        FriendLessonEntry(
                            dayOfWeek = dow,
                            startTime = s,
                            endTime = e,
                            subject = l.subject.trim(),
                            room = l.room.trim(),
                            teacher = l.teacherName.trim()
                        )
                    )
                }
            }
        }
        return FriendScheduleProfile(
            name = name.trim().ifBlank { "Мой шаблон" },
            lessons = entries.sortedWith(compareBy({ it.dayOfWeek }, { it.startTime }))
        )
    }

    fun exportShareCode(profile: FriendScheduleProfile): String {
        val root = JSONObject().apply {
            put("n", profile.name.take(40))
            val arr = JSONArray()
            profile.lessons.forEach { l ->
                arr.put(
                    JSONArray()
                        .put(l.dayOfWeek)
                        .put(l.startTime)
                        .put(l.endTime)
                        .put(l.subject.take(40))
                        .put(l.room.take(12))
                        .put(l.teacher.take(40))
                )
            }
            put("l", arr)
        }
        val bytes = root.toString().toByteArray(Charsets.UTF_8)
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(bytes) }
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(bos.toByteArray())
        return SHARE_PREFIX + b64
    }

    fun importShareCode(rawCode: String): Result<FriendScheduleProfile> = runCatching {
        val clean = rawCode.trim()
        val payload = when {
            clean.startsWith(SHARE_PREFIX) -> clean.removePrefix(SHARE_PREFIX)
            else -> throw IllegalArgumentException("Код должен начинаться с $SHARE_PREFIX")
        }
        val compressed = Base64.getUrlDecoder().decode(payload)
        val jsonStr = GZIPInputStream(ByteArrayInputStream(compressed)).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val root = JSONObject(jsonStr)
        val name = root.optString("n").trim().ifBlank { "Друг" }
        val arr = root.optJSONArray("l") ?: JSONArray()
        val lessons = mutableListOf<FriendLessonEntry>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONArray(i) ?: continue
            if (row.length() < 4) continue
            lessons.add(
                FriendLessonEntry(
                    dayOfWeek = row.optInt(0, 1).coerceIn(1, 7),
                    startTime = normalizeHm(row.optString(1, "08:30")),
                    endTime = normalizeHm(row.optString(2, "09:15")),
                    subject = row.optString(3, "Урок").trim().ifBlank { "Урок" },
                    room = if (row.length() > 4) row.optString(4, "").trim() else "",
                    teacher = if (row.length() > 5) row.optString(5, "").trim() else ""
                )
            )
        }
        FriendScheduleProfile(
            name = name,
            lessons = lessons.sortedWith(compareBy({ it.dayOfWeek }, { it.startTime }))
        )
    }

    fun compareDay(
        dayOfWeek: Int,
        myLessons: List<LessonScheduleItem>,
        friendProfile: FriendScheduleProfile,
        minWindowMinutes: Int = 15
    ): DayScheduleComparison {
        val myIntervals = myLessons
            .filter { !it.isCanceled }
            .mapNotNull { toMinuteRange(it.startTime, it.endTime) }
            .sortedBy { it.first }
        val friendLessons = friendProfile.lessons.filter { it.dayOfWeek == dayOfWeek }
        val friendIntervals = friendLessons
            .mapNotNull { toMinuteRange(it.startTime, it.endTime) }
            .sortedBy { it.first }

        val mergedAll = mergeIntervals(myIntervals + friendIntervals)
        val sharedWindows = mutableListOf<SharedFreeWindow>()
        for (i in 0 until mergedAll.lastIndex) {
            val gapStart = mergedAll[i].second
            val gapEnd = mergedAll[i + 1].first
            val dur = gapEnd - gapStart
            if (dur >= minWindowMinutes) {
                sharedWindows.add(
                    SharedFreeWindow(
                        startTime = formatMinutes(gapStart),
                        endTime = formatMinutes(gapEnd),
                        durationMinutes = dur,
                        label = "Общее окно $dur мин"
                    )
                )
            }
        }

        val mySubjects = myLessons
            .filter { !it.isCanceled }
            .map { it.subject.trim() }
            .filter { it.isNotBlank() }
            .associateBy { it.lowercase() }
        val matching = friendLessons
            .map { it.subject.trim() }
            .filter { it.isNotBlank() && it.lowercase() in mySubjects }
            .distinct()

        val maxMyEnd = myIntervals.maxOfOrNull { it.second }
        val maxFriendEnd = friendIntervals.maxOfOrNull { it.second }
        val bothFinish = if (maxMyEnd != null && maxFriendEnd != null) {
            formatMinutes(maxOf(maxMyEnd, maxFriendEnd))
        } else {
            null
        }

        return DayScheduleComparison(
            dayOfWeek = dayOfWeek,
            myBusySlots = myIntervals,
            friendBusySlots = friendIntervals,
            sharedFreeWindows = sharedWindows,
            matchingSubjects = matching,
            bothFinishAt = bothFinish
        )
    }

    internal fun encodeProfilesJson(list: List<FriendScheduleProfile>): String {
        val arr = JSONArray()
        list.forEach { p ->
            val obj = JSONObject()
                .put("id", p.id)
                .put("name", p.name)
                .put("note", p.note)
                .put("updatedAtMs", p.updatedAtMs)
            val lArr = JSONArray()
            p.lessons.forEach { l ->
                lArr.put(
                    JSONObject()
                        .put("id", l.id)
                        .put("dow", l.dayOfWeek)
                        .put("s", l.startTime)
                        .put("e", l.endTime)
                        .put("subj", l.subject)
                        .put("room", l.room)
                        .put("teacher", l.teacher)
                )
            }
            obj.put("lessons", lArr)
            arr.put(obj)
        }
        return arr.toString()
    }

    internal fun decodeProfilesJson(raw: String): List<FriendScheduleProfile> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val lArr = obj.optJSONArray("lessons") ?: JSONArray()
                val lessons = mutableListOf<FriendLessonEntry>()
                for (j in 0 until lArr.length()) {
                    val lObj = lArr.optJSONObject(j) ?: continue
                    lessons.add(
                        FriendLessonEntry(
                            id = lObj.optString("id").ifBlank { UUID.randomUUID().toString().take(8) },
                            dayOfWeek = lObj.optInt("dow", 1).coerceIn(1, 7),
                            startTime = normalizeHm(lObj.optString("s", "08:30")),
                            endTime = normalizeHm(lObj.optString("e", "09:15")),
                            subject = lObj.optString("subj", "Урок"),
                            room = lObj.optString("room", ""),
                            teacher = lObj.optString("teacher", "")
                        )
                    )
                }
                add(
                    FriendScheduleProfile(
                        id = obj.optString("id").ifBlank { UUID.randomUUID().toString().take(8) },
                        name = obj.optString("name").ifBlank { "Друг" },
                        note = obj.optString("note", ""),
                        lessons = lessons.sortedWith(compareBy({ it.dayOfWeek }, { it.startTime })),
                        updatedAtMs = obj.optLong("updatedAtMs", 0L)
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    internal fun mergeIntervals(intervals: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        if (intervals.isEmpty()) return emptyList()
        val sorted = intervals.sortedBy { it.first }
        val result = mutableListOf<Pair<Int, Int>>()
        var cur = sorted.first()
        for (i in 1 until sorted.size) {
            val next = sorted[i]
            if (next.first <= cur.second) {
                cur = cur.first to maxOf(cur.second, next.second)
            } else {
                result.add(cur)
                cur = next
            }
        }
        result.add(cur)
        return result
    }

    internal fun normalizeHm(raw: String): String {
        val clean = raw.trim().replace('.', ':')
        val m = Regex("(\\d{1,2}):(\\d{1,2})").find(clean) ?: return "08:30"
        val h = m.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: 8
        val min = m.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 30
        return "%02d:%02d".format(h, min)
    }

    private fun toMinuteRange(startHm: String, endHm: String): Pair<Int, Int>? {
        val s = runCatching { LocalTime.parse(normalizeHm(startHm)) }.getOrNull() ?: return null
        val e = runCatching { LocalTime.parse(normalizeHm(endHm)) }.getOrNull() ?: return null
        val sm = s.hour * 60 + s.minute
        val em = e.hour * 60 + e.minute
        return if (em > sm) sm to em else null
    }

    private fun formatMinutes(total: Int): String {
        val safe = total.coerceIn(0, 23 * 60 + 59)
        return "%02d:%02d".format(safe / 60, safe % 60)
    }

    fun dayNameShort(dow: Int): String = when (dow) {
        1 -> "Пн"
        2 -> "Вт"
        3 -> "Ср"
        4 -> "Чт"
        5 -> "Пт"
        6 -> "Сб"
        else -> "Вс"
    }

    fun dayNameFull(dow: Int): String = when (dow) {
        1 -> "Понедельник"
        2 -> "Вторник"
        3 -> "Среда"
        4 -> "Четверг"
        5 -> "Пятница"
        6 -> "Суббота"
        else -> "Воскресенье"
    }
}
