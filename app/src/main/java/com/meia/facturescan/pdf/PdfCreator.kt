package com.meia.facturescan.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import java.io.File

/**
 * Génération du PDF archivé à partir des photos/scans.
 * L'image est insérieure pleine page, sans compression destructive.
 */
object PdfCreator {

    fun fromImages(context: Context, imagePaths: List<String>, outputDir: File): File {
        require(imagePaths.isNotEmpty()) { "Aucune image à convertir" }
        val doc = PdfDocument()
        try {
            imagePaths.forEachIndexed { index, path ->
                val bmp = decodeScaled(path)
                val pageInfo = PdfDocument.PageInfo.Builder(595, 842, index + 1).create() // A4 en points
                val page = doc.startPage(pageInfo)
                val canvas: Canvas = page.canvas
                val margin = 24f
                val scale = minOf(
                    (595f - 2 * margin) / bmp.width,
                    (842f - 2 * margin) / bmp.height
                )
                val w = bmp.width * scale
                val h = bmp.height * scale
                canvas.drawBitmap(bmp, (595f - w) / 2f, (842f - h) / 2f, null)
                doc.finishPage(page)
                bmp.recycle()
            }
            val out = File(outputDir, "facture_${System.currentTimeMillis()}.pdf")
            outputDir.mkdirs()
            doc.writeTo(out.outputStream())
            return out
        } finally {
            doc.close()
        }
    }

    private fun decodeScaled(path: String, maxDim: Int = 2000): Bitmap {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / sample > maxDim) sample *= 2
        val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IllegalStateException("Image illisible : $path")
        return bmp
    }
}
