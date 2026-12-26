package com.cashtracker.app

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import com.cashtracker.app.domain.*
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Test

class PermanentDeletionStorageTest {
    @Test fun deletionScrubsSavedDraftAttachmentsAndOldBackupBeforeRestore(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"deletion-test-"+UUID.randomUUID()).apply{mkdirs()}
        val context=object:ContextWrapper(base){
            override fun getFilesDir()=File(root,"files").apply{mkdirs()}
            override fun getCacheDir()=File(root,"cache").apply{mkdirs()}
        }
        try{
            val store=CollectionStore(context)
            val p=Payment("pay-one",BigDecimal("20"),PaymentMethod.CASH)
            val q=Payment("pay-two",BigDecimal("10"),PaymentMethod.FAWRY)
            val row=Invoice("invoice-one",Customer("customer-one","Customer"),"101",BigDecimal("100"),listOf(p,q))
            val sheet=CollectionSheet("sheet-one","1","1","Agent",LocalDate.now(),listOf(row))
            val other=sheet.copy(id="sheet-two",number="2",invoices=emptyList())
            store.save(sheet);store.save(other)
            DraftStore(context).save(CollectionDraft(sheet,"","","","","CASH",""))
            val receipt=File(context.filesDir,"receipts/${p.id}/receipt.pdf").apply{parentFile!!.mkdirs();writeText("test receipt")}
            val retainedReceipt=File(context.filesDir,"receipts/${q.id}/receipt.pdf").apply{parentFile!!.mkdirs();writeText("other receipt")}
            val backup=CashLocalBackups.create(context)
            val oldBytes=backup.readBytes()
            PermanentDeletion.delete(context,sheet,row.id,p.id)
            assertFalse(receipt.exists());assertTrue(retainedReceipt.exists())
            assertEquals(BigDecimal("10"),store.read(sheet.id).paid)
            assertEquals(BigDecimal("90"),store.read(sheet.id).remaining)
            assertEquals(listOf(q),DraftStore(context).read()!!.sheet.invoices.single().payments)
            ZipFile(backup).use{zip->
                assertNull(zip.getEntry("receipts/${p.id}/receipt.pdf"))
                assertNotNull(zip.getEntry(PermanentDeletion.FILE))
                assertNotNull(zip.getEntry("collections/${other.id}.json"))
            }
            BackupRestore.restore(context,oldBytes.inputStream())
            assertEquals(listOf(q),store.read(sheet.id).invoices.single().payments)
            assertFalse(receipt.exists())
            PermanentDeletion.delete(context,store.read(sheet.id))
            assertEquals(listOf(other.id),store.ids())
            assertFalse(retainedReceipt.exists());assertNull(DraftStore(context).read())
            BackupRestore.restore(context,oldBytes.inputStream())
            assertEquals(listOf(other.id),store.ids())
            assertFalse(retainedReceipt.exists())
            assertTrue(runCatching{store.save(sheet)}.isFailure)
        }finally{root.deleteRecursively()}
    }
}
