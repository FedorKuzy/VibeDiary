package ru.mesh.expressive.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CdzCollageAndPackageHelperTest {

    @Test
    fun `chunkIntoCollageGroups splits more than 4 images into multiple collages`() {
        val items = (1..9).map { idx ->
            CdzCollageImageInput(
                bytes = byteArrayOf(idx.toByte()),
                fileName = "img_$idx.png",
                tag = "Изображение $idx",
                taskNumbers = listOf(idx.toString())
            )
        }

        val groups = CdzCollageAndPackageHelper.chunkIntoCollageGroups(items, maxPerCollage = 4)
        assertEquals(3, groups.size)
        assertEquals(4, groups[0].size)
        assertEquals(4, groups[1].size)
        assertEquals(1, groups[2].size)
    }

    @Test
    fun `buildAiPackagePrompt maps collages and keeps autofill instructions`() {
        val prompt = CdzCollageAndPackageHelper.buildAiPackagePrompt(
            formattedTasksText = "--- Задание 1 ---\nВычислите площадь",
            collageCellGroups = listOf(
                listOf("#1 (Зад. 1)", "#2 (Зад. 2)"),
                listOf("#5 (Зад. 4)")
            ),
            originalImagesCount = 5
        )

        assertTrue(prompt.contains("Коллаж 1: #1 (Зад. 1), #2 (Зад. 2)"))
        assertTrue(prompt.contains("Коллаж 2: #5 (Зад. 4)"))
        assertTrue(prompt.contains("```text"))
        assertTrue(prompt.contains("1) a"))
        assertTrue(prompt.contains("Вычислите площадь"))
    }

    @Test
    fun `buildOriginalsZipBytes packages originals without loose files`() {
        val items = listOf(
            CdzCollageImageInput(byteArrayOf(1, 2, 3), "a.png", "Изображение 1", listOf("1")),
            CdzCollageImageInput(byteArrayOf(4, 5, 6), "b.jpg", "Изображение 2", listOf("2"))
        )
        val zipBytes = CdzCollageAndPackageHelper.buildOriginalsZipBytes(items)
        val names = mutableListOf<String>()
        java.util.zip.ZipInputStream(zipBytes.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                names += entry.name
                entry = zis.nextEntry
            }
        }
        assertEquals(listOf("01_zad_1.png", "02_zad_2.jpg"), names)
    }

    @Test
    fun `isTextOrVectorPayload filters svg xml html json and empty payloads`() {
        assertTrue(CdzCollageAndPackageHelper.isTextOrVectorPayload(ByteArray(0)))
        assertTrue(CdzCollageAndPackageHelper.isTextOrVectorPayload("<svg xmlns=\"http://www.w3.org/2000/svg\"/>".toByteArray()))
        assertTrue(CdzCollageAndPackageHelper.isTextOrVectorPayload("  <?xml version=\"1.0\"?><svg/>".toByteArray()))
        assertTrue(CdzCollageAndPackageHelper.isTextOrVectorPayload("<!DOCTYPE html><html></html>".toByteArray()))
        assertTrue(CdzCollageAndPackageHelper.isTextOrVectorPayload("{\"error\":true}".toByteArray()))

        val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(24)
        val jpgHeader = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(28)
        assertFalse(CdzCollageAndPackageHelper.isTextOrVectorPayload(pngHeader))
        assertFalse(CdzCollageAndPackageHelper.isTextOrVectorPayload(jpgHeader))
    }

    @Test
    fun `renderPhotoCollage returns null for empty input without creating blank collage`() {
        assertNull(CdzCollageAndPackageHelper.renderPhotoCollage(emptyList(), 0, 1, 1, 12345L))
        val promptNoImages = CdzCollageAndPackageHelper.buildAiPackagePrompt(
            formattedTasksText = "--- Задание 1 ---\nНайдите x",
            collageCellGroups = emptyList(),
            originalImagesCount = 0
        )
        assertFalse(promptNoImages.contains("Коллаж 1:"))
        assertTrue(promptNoImages.contains("Найдите x"))
    }
}
