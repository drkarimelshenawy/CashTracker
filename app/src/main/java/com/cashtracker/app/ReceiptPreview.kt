package com.cashtracker.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File

object ReceiptPreview {
    fun pageCount(file: File): Int {
        if (file.extension != "pdf") return 1
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { it.pageCount }
        }
    }
    fun render(file: File, index: Int = 0): Bitmap {
        if (file.extension == "pdf") {
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    renderer.openPage(index).use { page ->
                        val scale = minOf(1600f/page.width,1600f/page.height)
                        Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),(page.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888).apply {
                            eraseColor(android.graphics.Color.WHITE)
                            page.render(this,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            }
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path,options)
        require(options.outWidth > 0 && options.outHeight > 0)
        var sample = 1
        while(maxOf(options.outWidth,options.outHeight)/sample > 1600) sample *= 2
        return requireNotNull(BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply { inSampleSize = sample }))
    }
}
