package ru.mesh.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.mesh.expressive.service.MeshPushInterceptorService

class MeshPushInterceptorTest {

    @Test
    fun `matches official MESH packages and ignores self or unrelated apps`() {
        assertTrue(MeshPushInterceptorService.isOfficialMeshPackage("ru.mes.dnevnik", "ru.mesh.vibediary"))
        assertTrue(MeshPushInterceptorService.isOfficialMeshPackage("ru.mos.dnevnik", "ru.mesh.vibediary"))
        assertTrue(MeshPushInterceptorService.isOfficialMeshPackage("ru.mos.school", "ru.mesh.vibediary"))
        assertFalse(MeshPushInterceptorService.isOfficialMeshPackage("ru.mesh.vibediary", "ru.mesh.vibediary"))
        assertFalse(MeshPushInterceptorService.isOfficialMeshPackage("org.telegram.messenger", "ru.mesh.vibediary"))
    }

    @Test
    fun `parses mark push and extracts grade value`() {
        val parsed = MeshPushInterceptorService.parseOfficialPushSummary(
            title = "Новая оценка",
            text = "Алгебра: выставлена оценка 5 за контрольную работу"
        )
        assertNotNull(parsed)
        assertTrue(parsed!!.isMarkRelated)
        assertEquals(5, parsed.detectedMark)

        val irrelevant = MeshPushInterceptorService.parseOfficialPushSummary(
            title = "Погода",
            text = "Завтра солнечно +15"
        )
        assertNull(irrelevant)
    }
}
