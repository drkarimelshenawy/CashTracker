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
        val context=object:ContextWrapper(base){
            override fun getFilesDir()=File(root,"files").apply{mkdirs()}
            override fun getCacheDir()=File(root,"cache").apply{mkdirs()}
        }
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
}
