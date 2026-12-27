package com.cashtracker.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.cashtracker.app.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile

class InvoicePhotoEditorStorageTest {
    @Test fun realImageEditReplaceAndRemoveWithoutChangingTheInvoice(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"invoice-editor-test-"+UUID.randomUUID()).apply{mkdirs()}
        val context=licensedStorageFixture(base,root)
        val attachments=File(base.cacheDir,"receipt-camera").apply{mkdirs()}
        val first=File.createTempFile("first-",".png",attachments)
        val next=File.createTempFile("next-",".jpg",attachments)
        val invalid=File.createTempFile("bad-",".png",attachments)
        fun uri(f:File)=FileProvider.getUriForFile(base,base.packageName+".receipts",f)
        try{
            val source=Bitmap.createBitmap(200,300,Bitmap.Config.ARGB_8888)
            source.eraseColor(Color.WHITE)
            for(y in 40 until 260)for(x in 20 until 180)source.setPixel(x,y,Color.RED)
            first.outputStream().use{assertTrue(source.compress(Bitmap.CompressFormat.PNG,100,it))}
            val points=floatArrayOf(.1f,.15f,.9f,.15f,.9f,.85f,.1f,.85f)
            val result=InvoicePhotoIO.render(source,0,points,false)
            try{assertEquals(160,result.width);assertEquals(210,result.height);assertEquals(Color.RED,result.getPixel(80,105))
                next.outputStream().use{assertTrue(result.compress(Bitmap.CompressFormat.JPEG,94,it))}
            }finally{source.recycle();result.recycle()}
            val invoice=Invoice(customer=Customer(name="عميل"),number="1",amount=BigDecimal("100"),payments=listOf(Payment(amount=BigDecimal("45"),method=PaymentMethod.CASH)))
            val second=Invoice(customer=Customer(name="عميل آخر"),number="2",amount=BigDecimal("90"))
            val sheet=CollectionSheet(number="7",agentName="مندوب",agentCode="1",date=LocalDate.now(),invoices=listOf(invoice,second))
            val collection=CollectionStore(context);collection.save(sheet)
            val photos=ReceiptStore(context,invoicePhotos=true)
            val old=photos.add(invoice.id,uri(first))
            val other=photos.add(second.id,uri(first))
            val backup=CashLocalBackups.create(context);val before=backup.readBytes()
            invalid.writeText("not an image")
            assertTrue(runCatching{photos.replace(invoice.id,old,uri(invalid))}.isFailure)
            assertEquals(listOf(old),photos.list(invoice.id))
            val replacement=photos.replace(invoice.id,old,uri(next))
            assertEquals(listOf(replacement),photos.list(invoice.id))
            assertFalse(old.exists());assertTrue(other.exists())
            val oldPath="invoice-photos/${invoice.id}/${old.name}"
            assertTrue(oldPath in PermanentDeletion.read(context.filesDir).invoicePhotoPaths)
            ZipFile(backup).use{assertNull(it.getEntry(oldPath))}
            BackupRestore.restore(context,before.inputStream())
            assertEquals(listOf(replacement),photos.list(invoice.id))
            assertEquals(sheet,collection.read(sheet.id))
            photos.remove(invoice.id,replacement)
            assertTrue(photos.list(invoice.id).isEmpty())
            assertEquals(sheet,collection.read(sheet.id))
            assertTrue(other.exists())
            assertTrue(PermanentDeletion.read(context.filesDir).invoices.isEmpty())
            assertTrue(PermanentDeletion.read(context.filesDir).payments.isEmpty())
        }finally{first.delete();next.delete();invalid.delete();root.deleteRecursively()}
    }
    @Test fun draftCropPromotionAndRevocationGuard(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"invoice-draft-test-"+UUID.randomUUID()).apply{mkdirs()}
        var allowed=true
        val context=licensedStorageFixture(base,root,allowed={allowed})
        val incoming=File.createTempFile("invoice-",".png",File(base.cacheDir,"receipt-camera").apply{mkdirs()})
        try{
            val b=Bitmap.createBitmap(100,160,Bitmap.Config.ARGB_8888);b.eraseColor(Color.BLUE)
            incoming.outputStream().use{assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,it))};b.recycle()
            val uri=FileProvider.getUriForFile(base,base.packageName+".receipts",incoming)
            val pending=ReceiptStore(context,invoicePhotos=true,staged=true)
            val original=pending.add("draft",uri)
            val staged=pending.stageForEditing("draft",original)
            assertTrue(staged.exists());staged.delete()
            assertEquals(original,pending.replace("draft",original,uri))
            assertTrue(pending.promote("draft","new-invoice"))
            val saved=ReceiptStore(context,invoicePhotos=true)
            val photo=saved.list("new-invoice").single()
            allowed=false
            assertTrue(runCatching{saved.remove("new-invoice",photo)}.isFailure)
            allowed=true
            assertEquals(listOf(photo),saved.list("new-invoice"))
        }finally{incoming.delete();root.deleteRecursively()}
    }
}
