package com.cashtracker.app

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.cashtracker.app.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.io.File
import java.util.UUID

class CompanyRemittanceStorageTest {
    @Test fun createWithRealImageAndDeleteKeepsCustomerPayments(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"remittance-test-"+UUID.randomUUID()).apply{mkdirs()}
        val context=licensedStorageFixture(base,root)
        val image=File.createTempFile("receipt-test-",".png",File(base.cacheDir,"receipt-camera").apply{mkdirs()})
        try{
            val bitmap=Bitmap.createBitmap(120,240,Bitmap.Config.ARGB_8888)
            image.outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
            bitmap.recycle()
            val uri=FileProvider.getUriForFile(base,base.packageName+".receipts",image)
            val store=CollectionStore(context)
            val invoice=Invoice(customer=Customer(name="عميل تجريبي"),number="1",amount=BigDecimal("100"),payments=listOf(Payment(amount=BigDecimal("80"),method=PaymentMethod.CASH)))
            val original=CollectionSheet(number="7",agentName="مندوب",agentCode="1",date=LocalDate.now(),invoices=listOf(invoice))
            store.save(original)
            // A selected receipt must be readable before save; preview never creates a remittance.
            val preview=decodeRemittancePreview(context,uri)
            try{assertEquals(120,preview.width);assertEquals(240,preview.height)}
            finally{preview.recycle()}
            assertTrue(store.read(original.id).remittances.isEmpty())
            val updated=store.addRemittance(original.id,BigDecimal("50"),uri)
            assertEquals(0,BigDecimal("30").compareTo(updated.pendingRemittance))
            val id=updated.remittances.single().id
            assertEquals(1,ReceiptStore(context).list(id).size)
            RemittanceReceiptValidation.validate(context.filesDir,listOf(updated))
            store.save(original.copy(agentName="مندوب معدل"))
            assertEquals(updated.remittances,store.read(original.id).remittances)
            val deleted=store.deleteRemittance(original.id,id)
            assertEquals(original.invoices,deleted.invoices)
            assertTrue(deleted.remittances.isEmpty())
            assertTrue(ReceiptStore(context).list(id).isEmpty())
            assertTrue(id in PermanentDeletion.read(context.filesDir).payments)
            assertEquals(0,BigDecimal("80").compareTo(deleted.pendingRemittance))
        }finally{image.delete();root.deleteRecursively()}
    }

    @Test fun receiptDoesNotMoveTableOrSignaturesAndExtraReceiptGetsOwnPage(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"remittance-pdf-"+UUID.randomUUID()).apply{mkdirs()}
        try{
            val invoice=Invoice(customer=Customer(name="شركة تجريبية"),number="520",amount=BigDecimal("2000"),
                payments=listOf(Payment(amount=BigDecimal("1200"),method=PaymentMethod.CASH)))
            // Deliberately NOT equal: printed total must remain the sum of customer payments.
            val sheet=CollectionSheet(number="12",agentName="مندوب تجريبي",agentCode="100",date=LocalDate.now(),invoices=listOf(invoice),
                remittances=listOf(CompanyRemittance(amount=BigDecimal("700"))))
            val photo=File(root,"receipt.png")
            val dummy=Bitmap.createBitmap(240,480,Bitmap.Config.ARGB_8888)
            dummy.eraseColor(android.graphics.Color.LTGRAY)
            photo.outputStream().use{dummy.compress(Bitmap.CompressFormat.PNG,100,it)}
            dummy.recycle()
            val plain=File(root,"plain.pdf")
            val attached=File(root,"attached.pdf")
            val multiple=File(root,"multiple.pdf")
            plain.outputStream().use{CollectionSheetPdf.write(licensedStorageFixture(base,root),sheet,it)}
            attached.outputStream().use{CollectionSheetPdf.write(licensedStorageFixture(base,root),sheet,it,remittanceReceipts=listOf("وصل تجريبي" to photo))}
            multiple.outputStream().use{CollectionSheetPdf.write(licensedStorageFixture(base,root),sheet,it,remittanceReceipts=listOf("وصل 1" to photo,"وصل 2" to photo))}
            fun render(file:File,expectedPages:Int):Bitmap {
                android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(file,android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use{renderer->
                    assertEquals(expectedPages,renderer.pageCount)
                    renderer.openPage(0).use{page->
                        val bmp=Bitmap.createBitmap(page.width,page.height,Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        return bmp
                    }
                }
            }
            val a=render(plain,1);val b=render(attached,1);val c=render(multiple,2)
            try{
                assertEquals(a.width,b.width);assertEquals(a.height,b.height)
                // The original table top (after template shift) is about 215 pixels.
                // Every pixel in the table, total row and signature area must be unchanged.
                val count=a.width*(a.height-215)
                val ap=IntArray(count);val bp=IntArray(count)
                a.getPixels(ap,0,a.width,0,215,a.width,a.height-215)
                b.getPixels(bp,0,b.width,0,215,b.width,b.height-215)
                assertArrayEquals(ap,bp)
                assertNotEquals(a.getPixel(100,100),b.getPixel(100,100))
                assertEquals(BigDecimal("1200"),sheet.paid)
            }finally{a.recycle();b.recycle();c.recycle()}
        }finally{root.deleteRecursively()}
    }

    @Test fun catalogDeletionDoesNotChangeAnyFinancialRecordOrBringBackOldDirectoryEntry(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"catalog-delete-test-"+UUID.randomUUID()).apply{mkdirs()}
        val context=licensedStorageFixture(base,root)
        try{
            val catalog=CustomerStore(context)
            val deleted=catalog.add("عميل 1");val other=catalog.add("عميل 2")
            val invoice=Invoice(customer=deleted,number="1",amount=BigDecimal("300"),payments=listOf(Payment(amount=BigDecimal("200"),method=PaymentMethod.CASH)))
            val sheet=CollectionSheet(number="8",agentName="مندوب",agentCode="1",date=LocalDate.now(),invoices=listOf(invoice))
            val store=CollectionStore(context);store.save(sheet)
            val oldZip=java.io.ByteArrayOutputStream().also{BackupExport.write(context,it)}.toByteArray()
            val before=File(context.filesDir,"collections/"+sheet.id+".json").readBytes()
            catalog.removeFromCatalog(deleted.id)
            assertEquals(listOf(other),catalog.read())
            assertEquals(sheet,store.read(sheet.id))
            assertArrayEquals(before,File(context.filesDir,"collections/"+sheet.id+".json").readBytes())
            assertTrue(deleted.id in PermanentDeletion.read(context.filesDir).catalogCustomers)
            BackupRestore.restore(context,java.io.ByteArrayInputStream(oldZip))
            assertEquals(listOf(other),catalog.read())
            assertEquals(sheet,store.read(sheet.id))
        }finally{root.deleteRecursively()}
    }
}
