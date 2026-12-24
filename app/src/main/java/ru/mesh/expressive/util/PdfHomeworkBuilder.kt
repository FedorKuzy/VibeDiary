package ru.mesh.expressive.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

data class BuiltHomeworkPdf(
    val fileUri: Uri,
    val cacheFile: File,
    val fileName: String,
    val pageCount: Int,
    val sizeBytes: Long
) {
    val readableSize: String
        get() = if (sizeBytes >= 1024 * 1024) {
            String.format(java.util.Locale.US, "%.2f МБ", sizeBytes / (1024f * 1024f))
        } else {
            "${(sizeBytes / 1024L).coerceAtLeast(1L)} КБ"
        }
}

object PdfHomeworkBuilder {

    const val MAX_PDF_BYTES = 4_500_000L

    internal fun computeScaledDimensions(srcWidth: Int, srcHeight: Int, maxLongSide: Int): Pair<Int, Int> {
        if (srcWidth <= 0 || srcHeight <= 0 || maxLongSide <= 0) return 1 to 1
        val longest = maxOf(srcWidth, srcHeight)
        if (longest <= maxLongSide) return srcWidth to srcHeight
        val ratio = maxLongSide.toFloat() / longest.toFloat()
        val w = (srcWidth * ratio).toInt().coerceAtLeast(1)
        val h = (srcHeight * ratio).toInt().coerceAtLeast(1)
        return w to h
    }

    fun buildCompressedPdfFromImages(
        context: Context,
        imageUris: List<Uri>,
        lessonSubject: String
    ): Result<BuiltHomeworkPdf> = runCatching {
        if (imageUris.isEmpty()) error("Выберите хотя бы одно фото")

        val outDir = File(context.cacheDir, "pdf_homework").apply {
            mkdirs()
            val cutoff = System.currentTimeMillis() - 3600_000L
            listFiles()?.forEach { f -> if (f.lastModified() < cutoff) runCatching { f.delete() } }
        }
        val stamp = System.currentTimeMillis()
        val cleanSubj = lessonSubject.lowercase().replace(Regex("[^a-zа-я0-9]+"), "_").trim('_').take(18)
            .ifBlank { "homework" }
        val fileName = "${cleanSubj}_${stamp}.pdf"
        val outFile = File(outDir, fileName)

        val qualitySteps = listOf(
            1320 to 80,
            1020 to 65,
            820 to 52
        )

        var builtPages = 0
        for ((maxDim, jpegQuality) in qualitySteps) {
            builtPages = writePdfPass(context, imageUris, outFile, maxDim, jpegQuality)
            if (builtPages <= 0) error("Не удалось декодировать выбранные изображения")
            if (outFile.length() <= MAX_PDF_BYTES) break
        }

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        BuiltHomeworkPdf(
            fileUri = uri,
            cacheFile = outFile,
            fileName = fileName,
            pageCount = builtPages,
            sizeBytes = outFile.length()
        )
    }

    fun copyPdfToDownloads(context: Context, pdf: BuiltHomeworkPdf): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, pdf.fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/MeshExpressive")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val outUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(outUri)?.use { out ->
                pdf.cacheFile.inputStream().use { input -> input.copyTo(out) }
            }
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(outUri, done, null, null)
        } else {
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            val dir = File(baseDir, "MeshExpressive").apply { mkdirs() }
            pdf.cacheFile.copyTo(File(dir, pdf.fileName), overwrite = true)
        }
        pdf.fileName
    }.getOrNull()

    private fun writePdfPass(
        context: Context,
        uris: List<Uri>,
        outFile: File,
        maxLongSide: Int,
        jpegQuality: Int
    ): Int {
        val pdfDoc = PdfDocument()
        var pageCount = 0
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        try {
            uris.forEach { uri ->
                val bmp = decodeAndCompressPageBitmap(context, uri, maxLongSide, jpegQuality) ?: return@forEach
                try {
                    pageCount++
                    val pageInfo = PdfDocument.PageInfo.Builder(bmp.width, bmp.height, pageCount).create()
                    val page = pdfDoc.startPage(pageInfo)
                    val canvas: Canvas = page.canvas
                    canvas.drawColor(Color.WHITE)
                    canvas.drawBitmap(bmp, 0f, 0f, paint)
                    pdfDoc.finishPage(page)
                } finally {
                    bmp.recycle()
                }
            }
            if (pageCount > 0) {
                FileOutputStream(outFile).use { fos ->
                    pdfDoc.writeTo(fos)
                }
            }
        } finally {
            pdfDoc.close()
        }
        return pageCount
    }

    private fun decodeAndCompressPageBitmap(
        context: Context,
        uri: Uri,
        maxLongSide: Int,
        jpegQuality: Int
    ): Bitmap? {
        val resolver = context.contentResolver
        val orientationDeg = resolver.openInputStream(uri)?.use { stream ->
            val exif = runCatching { ExifInterface(stream) }.getOrNull()
            when (exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var inSample = 1
        while (bounds.outWidth / inSample > maxLongSide * 2 || bounds.outHeight / inSample > maxLongSide * 2) {
            inSample *= 2
        }

        val raw = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = inSample })
        } ?: return null

        val rotated = if (orientationDeg != 0f) {
            val matrix = Matrix().apply { postRotate(orientationDeg) }
            val r = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (r !== raw) raw.recycle()
            r
        } else {
            raw
        }

        val (tw, th) = computeScaledDimensions(rotated.width, rotated.height, maxLongSide)
        val scaled = if (tw != rotated.width || th != rotated.height) {
            val s = Bitmap.createScaledBitmap(rotated, tw, th, true)
            if (s !== rotated) rotated.recycle()
            s
        } else {
            rotated
        }

        val jpegStream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality, jpegStream)
        scaled.recycle()
        val compressedBytes = jpegStream.toByteArray()
        return BitmapFactory.decodeByteArray(compressedBytes, 0, compressedBytes.size)
    }
}
