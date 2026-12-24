package ru.mesh.expressive.util

import com.google.gson.JsonNull
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.data.local.CookieRefresh
import ru.mesh.expressive.data.local.VibeAdvancedSettings
import ru.mesh.expressive.data.model.LessonScheduleItem
import ru.mesh.expressive.data.model.MarkItem
import ru.mesh.expressive.data.model.SubjectPeriodInfo
import ru.mesh.expressive.data.model.SubjectSummary
import ru.mesh.expressive.data.remote.OAuthManager
import ru.mesh.expressive.data.repository.MoskvenokSnapshot
import ru.mesh.expressive.widget.MeshScheduleWidgetProvider
import ru.mesh.expressive.widget.MoskvenokQrWidgetProvider
import ru.mesh.expressive.widget.NextLessonCompactWidgetProvider
import java.time.LocalDate
import java.time.LocalTime
import java.util.Base64

class V52NotifQrAuthWidgetBugFixTest {

    private fun jwt(expSeconds: Long): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        val header = enc.encodeToString("""{"alg":"none"}""".toByteArray())
        val payload = enc.encodeToString("""{"exp":$expSeconds}""".toByteArray())
        return "$header.$payload.sig"
    }

    @Test
    fun `resolveActivePeriod and computeSubjectAverageShift strictly respect studyPeriodMode when MESH mixes semesters and trimesters`() {
        val today = "2026-12-10"
        val septMark = MarkItem(id = "m1", subject = "Алгебра", value = 3, rawValue = "3", weight = 1.0, date = "2026-09-20")
        val decMarkOld = MarkItem(id = "m2", subject = "Алгебра", value = 5, rawValue = "5", weight = 1.0, date = "2026-12-01")
        val decMarkNew = MarkItem(id = "m3", subject = "Алгебра", value = 5, rawValue = "5", weight = 1.0, date = "2026-12-10")

        val sem1Marks = listOf(septMark, decMarkOld, decMarkNew)
        val trim2Marks = listOf(decMarkOld, decMarkNew)

        val mixedSubject = SubjectSummary(
            subject = "Алгебра",
            marks = sem1Marks,
            periods = listOf(
                SubjectPeriodInfo(
                    title = "1 полугодие",
                    startDate = "2026-09-01",
                    endDate = "2026-12-31",
                    marks = sem1Marks
                ),
                SubjectPeriodInfo(
                    title = "2 триместр",
                    startDate = "2026-11-20",
                    endDate = "2027-02-20",
                    marks = trim2Marks
                )
            )
        )

        // When user explicitly selected SEMESTERS, MUST pick "1 полугодие" even though "2 триместр" is narrower!
        val semShift = MarksNotificationManager.computeSubjectAverageShiftForNewMark(
            subj = mixedSubject,
            newMark = decMarkNew,
            showWeighted = true,
            todayIso = today,
            periodMode = "SEMESTERS"
        )
        assertEquals("1 полугодие", semShift.periodTitle)
        // Before: (3 + 5) / 2 = 4.00; After: (3 + 5 + 5) / 3 = 4.333...
        assertEquals(4.0, semShift.beforeAvg!!, 0.001)
        assertEquals(13.0 / 3.0, semShift.afterAvg!!, 0.001)

        // When user explicitly selected TRIMESTERS, MUST pick "2 триместр" (never mix September mark!)
        val trimShift = MarksNotificationManager.computeSubjectAverageShiftForNewMark(
            subj = mixedSubject,
            newMark = decMarkNew,
            showWeighted = true,
            todayIso = today,
            periodMode = "TRIMESTERS"
        )
        assertEquals("2 триместр", trimShift.periodTitle)
        assertEquals(5.0, trimShift.beforeAvg!!, 0.001)
        assertEquals(5.0, trimShift.afterAvg!!, 0.001)

        // Fallback to referencePeriods (corePeriods) when subj.periods only has trimesters but user chose SEMESTERS
        val trimesterOnlySubj = mixedSubject.copy(
            periods = listOf(
                SubjectPeriodInfo(
                    title = "2 триместр",
                    startDate = "2026-11-20",
                    endDate = "2027-02-20",
                    marks = trim2Marks
                )
            )
        )
        val coreRefPeriods = listOf(
            SubjectPeriodInfo(title = "1 полугодие", startDate = "2026-09-01", endDate = "2026-12-31")
        )
        val (scopedMarks, resolvedPeriod) = MarksNotificationManager.extractActivePeriodMarks(
            subj = trimesterOnlySubj,
            referencePeriods = coreRefPeriods,
            referenceDateIso = today,
            todayIso = today,
            periodMode = "SEMESTERS"
        )
        assertEquals("1 полугодие", resolvedPeriod?.title)
        assertEquals(3, scopedMarks.size)
    }

    @Test
    fun `MarksChangeLogStore normalizes dd-MM-yyyy rejects malformed dates merges duplicate subjects and tolerates null gson fields`() {
        assertEquals("2026-12-24", MarksChangeLogStore.normalizeIsoDate("24.12.2026"))
        assertEquals("2026-12-24", MarksChangeLogStore.normalizeIsoDate("2026-12-24T10:15:00Z"))
        assertEquals("", MarksChangeLogStore.normalizeIsoDate("2026-99-99"))
        assertEquals("", MarksChangeLogStore.normalizeIsoDate("31.02.2026"))
        assertEquals("—", MarksChangeLogStore.formatShortRuDate("2026-99-99"))

        // Duplicate subjects in opposite order produce zero false diffs
        val mA = MarkItem(id = "a1", subject = "Английский язык", value = 5, rawValue = "5", date = "2026-12-20")
        val mB = MarkItem(id = "b1", subject = "Английский язык", value = 4, rawValue = "4", date = "2026-12-21")
        val oldList = listOf(
            SubjectSummary(subject = "Английский язык", marks = listOf(mA)),
            SubjectSummary(subject = "Английский язык", marks = listOf(mB))
        )
        val newList = listOf(
            SubjectSummary(subject = "Английский язык", marks = listOf(mB)),
            SubjectSummary(subject = "Английский язык", marks = listOf(mA))
        )
        val diff = MarksChangeLogStore.computeMarksJournalDiff(oldList, newList, todayIso = "2026-12-24")
        assertTrue("Expected zero diffs for reordered duplicate subjects, got $diff", diff.isEmpty())

        // Malformed serialized JSON with null enum/fields must not crash deserialize
        val corruptedJson = """[{"id":"1","timestampMs":1000,"subject":"Физика","type":null,"summary":"x","details":null},{"id":"2","timestampMs":2000,"subject":"Химия","type":"ADDED","summary":"ok","details":null}]"""
        val restored = MarksChangeLogStore.deserialize(corruptedJson)
        assertEquals(1, restored.size)
        assertEquals("Химия", restored[0].subject)
        assertEquals("", restored[0].details)
    }

    @Test
    fun `parseMeshFeedEvent handles JsonNull fields malformed dates and formats teacher name patronymic`() {
        val obj = JsonObject().apply {
            add("id", JsonNull.INSTANCE)
            addProperty("event_type", "update_lesson")
            addProperty("subject_name", "Физика")
            addProperty("lesson_date", "2026-99-99")
            add("room_number", JsonNull.INSTANCE)
            addProperty("new_teacher_name", "Петрова Елена Сергеевна")
        }
        val parsed = MarksNotificationManager.parseMeshFeedEvent(obj)
        assertNotNull(parsed)
        assertTrue(parsed!!.expandedBody.contains("Учитель: Елена Сергеевна"))
        assertFalse(parsed.expandedBody.contains("99.99"))

        assertEquals("del_mid:42", MarksNotificationManager.crossPathDeleteKey(42L))
        assertEquals("final_x:алгебра|5", MarksNotificationManager.crossPathFinalMarkKey(" Алгебра ", " 5 "))
    }

    @Test
    fun `MoskvenokQrSchoolGate ignores stale yesterday blank-date canceled lesson and allows today fallback window`() {
        val wed = "2026-10-14"
        val tue = "2026-10-13"
        val tueStart = MoskvenokQrScheduleStore.parseLocalDateTimeMs(tue, "08:30")!!
        val tueEnd = MoskvenokQrScheduleStore.parseLocalDateTimeMs(tue, "09:15")!!
        val wedNow = MoskvenokQrScheduleStore.parseLocalDateTimeMs(wed, "08:00")!!

        val staleCanceledYesterday = listOf(
            LessonScheduleItem(
                id = "stale_1",
                subject = "История",
                date = "",
                beginUtcMs = tueStart,
                endUtcMs = tueEnd,
                isCanceled = true
            )
        )
        val settings = VibeAdvancedSettings(moskvenokLessonPreFetchEnabled = true)

        val decision = MoskvenokQrSchoolGate.isSchoolRefreshAllowed(
            nowMs = wedNow,
            todayLessons = staleCanceledYesterday,
            vacations = emptyList(),
            settings = settings
        )
        assertTrue("Stale yesterday canceled lesson must NOT block today's school gate", decision.allowed)

        val triggers = MoskvenokQrScheduleStore.computeEffectiveScheduledTriggers(
            todayLessons = staleCanceledYesterday,
            tomorrowLessons = emptyList(),
            todayIso = wed,
            tomorrowIso = "2026-10-15",
            nowMs = MoskvenokQrScheduleStore.parseLocalDateTimeMs(wed, "07:00")!!,
            settings = settings
        )
        assertTrue("Expected fallback school triggers when only stale yesterday lessons exist", triggers.isNotEmpty())
    }

    @Test
    fun `CookieRefresh rejects deleted or expired aupd_token and ignores json null values`() {
        val cookies = linkedMapOf("aupd_token" to "old_tok", "Ltpatoken2" to "keep")
        CookieRefresh.applySetCookieHeader("aupd_token=deleted; Max-Age=0; Path=/", cookies)
        assertNull(cookies["aupd_token"])
        assertEquals("keep", cookies["Ltpatoken2"])

        val nowSec = System.currentTimeMillis() / 1000L
        val freshJwt = jwt(nowSec + 3600L)
        val expiredJwt = jwt(nowSec - 3600L)
        assertFalse(CookieRefresh.isValidRotatedAupdToken("deleted", "old"))
        assertFalse(CookieRefresh.isValidRotatedAupdToken("not-a-jwt", "old"))
        assertFalse(CookieRefresh.isValidRotatedAupdToken(expiredJwt, "old"))
        assertTrue(CookieRefresh.isValidRotatedAupdToken(freshJwt, "old"))

        val parsedObj = CookieRefresh.parseJar("""{"aupd_token":null,"Ltpatoken2":"abc"}""")
        assertFalse(parsedObj.containsKey("aupd_token"))
        assertEquals("abc", parsedObj["Ltpatoken2"])

        val parsedArr = CookieRefresh.parseJar("""[{"name":"aupd_token","value":null},{"name":"session-cookie","value":"xyz"}]""")
        assertFalse(parsedArr.containsKey("aupd_token"))
        assertEquals("xyz", parsedArr["session-cookie"])
    }

    @Test
    fun `OAuthManager does not invalidate mesh refresh token on captcha or WAF 403 block`() {
        assertFalse(OAuthManager.shouldInvalidateMeshRefreshToken(403, "<html>SmartCaptcha: подтвердите, что вы не робот</html>"))
        assertFalse(OAuthManager.shouldInvalidateMeshRefreshToken(429, "Too Many Requests"))
        assertTrue(OAuthManager.shouldInvalidateMeshRefreshToken(401, """{"msg":"token_expired"}"""))
    }

    @Test
    fun `widgets filter stale cached days normalize room format teacher patronymic and flag stale QR`() {
        val today = LocalDate.of(2026, 12, 10)
        val yesterday = today.minusDays(1)
        val tomorrow = today.plusDays(1)

        // Stale yesterday lesson in todayLessons must be skipped in favor of tomorrow
        val staleToday = listOf(
            LessonScheduleItem(
                lessonNumber = 1,
                subject = "Старый урок",
                date = yesterday.toString(),
                startTime = "08:30",
                endTime = "09:15"
            )
        )
        val freshTomorrow = listOf(
            LessonScheduleItem(
                lessonNumber = 1,
                subject = "Геометрия",
                date = tomorrow.toString(),
                startTime = "8:30",
                endTime = "9:15",
                room = "Каб. 305",
                teacherName = "Иванова Мария Петровна"
            ),
            LessonScheduleItem(
                lessonNumber = 2,
                subject = "Физика",
                date = tomorrow.toString(),
                startTime = "10:00",
                endTime = "10:45",
                room = "—"
            )
        )

        val schedSnap = MeshScheduleWidgetProvider.computeWidgetSnapshot(
            todayLessons = staleToday,
            tomorrowLessons = freshTomorrow,
            weekSchedule = emptyMap(),
            summaries = emptyList(),
            homeworks = emptyList(),
            showWeightedGpa = true,
            nowDate = today,
            nowTime = LocalTime.of(9, 0)
        )
        assertEquals("Завтра", schedSnap.dayLabel)
        assertEquals("Геометрия", schedSnap.rows[0].subject)
        assertTrue(schedSnap.rows[0].meta.contains("каб. 305"))
        assertFalse(schedSnap.rows[0].meta.contains("Каб."))
        assertTrue(schedSnap.rows[0].meta.contains("Мария Петровна"))

        val compactSnap = NextLessonCompactWidgetProvider.computeCompactSnapshot(
            todayLessons = staleToday,
            tomorrowLessons = freshTomorrow,
            weekSchedule = emptyMap(),
            nowDate = today,
            nowTime = LocalTime.of(9, 0)
        )
        assertEquals("Геометрия", compactSnap.subject)
        assertEquals("каб. 305 · Мария Петровна", compactSnap.roomText)
        assertEquals("завтра 08:30", compactSnap.countdownText)

        // Moskvenok QR widget subtitle distinguishes fresh today, expired today, yesterday, and disabled
        val nowMs = MoskvenokQrScheduleStore.parseLocalDateTimeMs("2026-10-14", "10:00")!!
        val freshTodaySnap = MoskvenokSnapshot(
            enabled = true,
            barcodePayload = "QR_OK",
            validTimeMs = 30 * 60_000L,
            fetchedAtMs = MoskvenokQrScheduleStore.parseLocalDateTimeMs("2026-10-14", "09:50")!!
        )
        assertEquals("QR от 09:50 · 1 тап (100%)", MoskvenokQrWidgetProvider.formatWidgetSubtitle(freshTodaySnap, nowMs))

        val expiredTodaySnap = freshTodaySnap.copy(
            fetchedAtMs = MoskvenokQrScheduleStore.parseLocalDateTimeMs("2026-10-14", "08:30")!!,
            validTimeMs = 20 * 60_000L
        )
        assertTrue(MoskvenokQrWidgetProvider.formatWidgetSubtitle(expiredTodaySnap, nowMs).contains("истёк"))

        val yesterdaySnap = freshTodaySnap.copy(
            fetchedAtMs = MoskvenokQrScheduleStore.parseLocalDateTimeMs("2026-10-13", "08:30")!!
        )
        assertTrue(MoskvenokQrWidgetProvider.formatWidgetSubtitle(yesterdaySnap, nowMs).contains("13.10"))

        val disabledSnap = freshTodaySnap.copy(enabled = false)
        assertEquals("1 тап — проход (100% яркость)", MoskvenokQrWidgetProvider.formatWidgetSubtitle(disabledSnap, nowMs))
    }
}
