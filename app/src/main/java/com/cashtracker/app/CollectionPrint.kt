package com.cashtracker.app

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.*
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfDocument
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import java.io.File
import com.cashtracker.app.domain.CollectionSheet

object CollectionPrint {
    fun start(context: Context, sheet: CollectionSheet, receipts: List<Pair<String,File>>,remittanceReceipts:List<Pair<String,File>> = emptyList(),options:CollectionOutputOptions=CollectionOutputOptions()) {
        val file = File.createTempFile("collection-", ".pdf", context.cacheDir)
        try {
            file.outputStream().use { CollectionSheetPdf.write(context,sheet,it,receipts = receipts,remittanceReceipts=remittanceReceipts,options=options) }
            val count = ReceiptPreview.pageCount(file)
            val manager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
            manager.print("CashTracker", object : PrintDocumentAdapter() {
                override fun onLayout(oldAttributes: PrintAttributes?, newAttributes: PrintAttributes, cancellationSignal: CancellationSignal, callback: LayoutResultCallback, extras: Bundle?) {
                    if(cancellationSignal.isCanceled) callback.onLayoutCancelled()
                    else if(newAttributes.mediaSize != PrintAttributes.MediaSize.ISO_A4) callback.onLayoutFailed("اختر A4 رأسي")
                    else callback.onLayoutFinished(PrintDocumentInfo.Builder("CashTracker.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(count).build(),oldAttributes != newAttributes)
                }
                override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor, cancellationSignal: CancellationSignal, callback: WriteResultCallback) {
                    try {
                        CollectionSheetPdf.checkManualAttachments(context,sheet,options)
                        require(PermanentDeletion.read(context.filesDir).filter(sheet)==sheet)
                        if(cancellationSignal.isCanceled) { callback.onWriteCancelled(); return }
                        val all = (0 until count).all { i -> pages.any { i in it.start..it.end } }
                        if(!all) { callback.onWriteFailed("اختر جميع الصفحات للحفاظ على جودة النموذج"); return }
                        ParcelFileDescriptor.AutoCloseOutputStream(destination).use { out -> file.inputStream().use { it.copyTo(out) } }
                        if(cancellationSignal.isCanceled) callback.onWriteCancelled()
                        else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch(e: Exception) { callback.onWriteFailed("تعذر إرسال الكشف للطباعة") }
                }
                override fun onFinish() { file.delete() }
            }, PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).setMinMargins(PrintAttributes.Margins.NO_MARGINS).build())
        } catch(e: Exception) { file.delete(); throw e }
    }
}
