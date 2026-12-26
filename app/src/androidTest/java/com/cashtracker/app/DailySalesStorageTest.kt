package com.cashtracker.app

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.UUID
import com.cashtracker.app.domain.*
import java.math.BigDecimal

class DailySalesStorageTest {
    @Test fun firstOpenSeedsCompanyCatalogWithoutOverwritingAccountChoices(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"sales-seed-"+UUID.randomUUID()).apply{mkdirs()}
        try{
            val first=DailySalesStore(licensedStorageFixture(base,root,"first"))
            assertEquals(86,first.catalogOrInitialize().size)
            assertEquals(86,first.open("مندوب","1",LocalDate.now()).rows.size)
            val custom=first.catalog().drop(1)
            first.saveCatalog(custom,first.catalog())
            assertEquals(custom.map{it.id},first.catalogOrInitialize().map{it.id})
            first.saveCatalog(emptyList(),custom)
            assertTrue(first.catalogOrInitialize().isEmpty())
            val second=DailySalesStore(licensedStorageFixture(base,root,"second"))
            assertEquals(86,second.catalogOrInitialize().size)
            assertTrue(first.catalog().isEmpty())
        }finally{root.deleteRecursively()}
    }

    @Test fun numberingSurvivesReorderDeletionAndHistoricalReports(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"sales-number-"+UUID.randomUUID()).apply{mkdirs()}
        try{
            val context=licensedStorageFixture(base,root,"first")
            val store=DailySalesStore(context)
            val template=store.catalogOrInitialize()
            val alpha=DailySalesPolicy.Product("custom-alpha","صنف تجريبي أ","",DailySalesPolicy.Category.PULSES,"","")
            val beta=DailySalesPolicy.Product("custom-beta","صنف تجريبي ب","",DailySalesPolicy.Category.SPICES,"","")
            store.saveCatalog(template+alpha,template)
            val initial=store.productNumbers()
            assertEquals(1,initial["company-001"])
            assertEquals(86,initial["company-086"])
            assertEquals(87,initial[alpha.id])
            val recorded=store.save(store.open("مندوب","1",LocalDate.now()))
            val before=store.catalog()
            store.saveCatalog(before.filterNot{it.id==alpha.id}.reversed()+beta,before)
            val reopened=DailySalesStore(context).productNumbers()
            assertEquals(87,reopened[alpha.id])
            assertEquals(88,reopened[beta.id])
            assertEquals(1,reopened["company-001"])
            assertEquals(recorded.rows.map{it.product.id},store.reports().single().rows.map{it.product.id})
        }finally{root.deleteRecursively()}
    }
    @Test fun independentDailyTotalsRetainSnapshotsAndBackup(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"sales-test-"+UUID.randomUUID()).apply{mkdirs()}
        fun sandbox(name:String)=licensedStorageFixture(base,root,name)
        val context=sandbox("first")
        try{
            val store=DailySalesStore(context)
            assertTrue(store.catalog().isEmpty())
            val catalog=DailySalesCatalog.companyTemplate()
            store.saveCatalog(catalog,emptyList())
            assertEquals(86,store.catalog().size)
            val invoice=Invoice(customer=Customer(name="عميل تجريبي"),number="1",amount=BigDecimal("100"),payments=listOf(Payment(amount=BigDecimal("80"),method=PaymentMethod.CASH)))
            val finance=CollectionSheet(number="1",agentName="مندوب",agentCode="1",date=LocalDate.now(),invoices=listOf(invoice))
            CollectionStore(context).save(finance)
            val before=File(context.filesDir,"collections/"+finance.id+".json").readBytes()
            val today=LocalDate.now()
            val blank=store.open("مندوب","1",today)
            val edited=blank.copy(rows=blank.rows.mapIndexed{i,r->if(i==0)r.copy(quarters=2)else r})
            val saved=store.save(edited)
            assertNotNull(saved.revision)
            assertEquals(2,store.open("مندوب","1",today).rows.first().quarters)
            assertEquals(0,store.open("مندوب آخر","2",today).soldCount)
            assertEquals(0,store.open("مندوب","1",today.minusDays(1)).soldCount)
            assertTrue(runCatching{store.save(edited)}.isFailure)
            val first=store.catalog().first()
            store.saveCatalog(store.catalog().drop(1),store.catalog())
            assertEquals(first.name,store.reports().single().rows.first().product.name)
            assertArrayEquals(before,File(context.filesDir,"collections/"+finance.id+".json").readBytes())
            val zip=ByteArrayOutputStream().also{BackupExport.write(context,it)}.toByteArray()
            val restored=sandbox("restored")
            BackupRestore.restore(restored,ByteArrayInputStream(zip))
            val restoredStore=DailySalesStore(restored)
            assertEquals(85,restoredStore.catalog().size)
            assertEquals("0.5",DailySalesPolicy.decimal(restoredStore.reports().single().rows.first().quarters))
            assertEquals(finance,CollectionStore(restored).read(finance.id))
            val pdf=File(root,"sales.pdf")
            pdf.outputStream().use{DailySalesPdf.write(context,saved,it)}
            android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(pdf,android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use{assertEquals(2,it.pageCount)}
        }finally{root.deleteRecursively()}
    }
    @Test fun importRequiresClassificationAndNeverGuesses(){
        val csv="اسم الصنف,التصنيف,العلامة التجارية,تكوين العبوة\nصنف تجريبي,توابل,شركة,24\n"
        val result=DailySalesImport.products(ByteArrayInputStream(csv.toByteArray()))
        assertEquals(1,result.size)
        assertEquals(DailySalesPolicy.Category.SPICES,result.single().category)
        assertEquals("",result.single().caseConfiguration)
        val invalid="اسم الصنف,الوحدة\nأرز,بالتة\n"
        assertTrue(runCatching{DailySalesImport.products(ByteArrayInputStream(invalid.toByteArray()))}.isFailure)
    }
    @Test fun renderPrivatePreviewOfTheTwoPageSalesForm(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val rows=DailySalesCatalog.companyTemplate().mapIndexed{i,p->
            val q=when {
                i%11==0 && p.allowsFractions()->18
                i%13==0 && p.allowsFractions()->3
                i%9==0 && !p.allowsFractions()->12
                else->0
            }
            SalesReportRow(p,q)
        }
        val report=DailySalesReport("مندوب تجريبي","100",LocalDate.of(2026,12,26),rows,null)
        val pdf=File(base.cacheDir,"sales-preview.pdf")
        pdf.outputStream().use{DailySalesPdf.write(licensedStorageFixture(base,File(base.cacheDir,"sales-preview-fixture").apply{mkdirs()}),report,it)}
        android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(pdf,android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use{renderer->
            assertEquals(2,renderer.pageCount)
            repeat(renderer.pageCount){i->renderer.openPage(i).use{page->
                assertEquals(595,page.width);assertEquals(842,page.height)
                val image=android.graphics.Bitmap.createBitmap(page.width,page.height,android.graphics.Bitmap.Config.ARGB_8888)
                page.render(image,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                image.recycle()
            }}
        }
        // Test-only, synthetic document: retain the compressed sample in bounded
        // logcat chunks, independent of APK cleanup or emulator filesystem copies.
        val zipped=ByteArrayOutputStream().also{out->java.util.zip.GZIPOutputStream(out).use{gz->pdf.inputStream().use{it.copyTo(gz)}}}.toByteArray()
        val chunks=android.util.Base64.encodeToString(zipped,android.util.Base64.NO_WRAP).chunked(2500)
        chunks.forEachIndexed{i,chunk->android.util.Log.i("CT_SALES_PREVIEW","CT_PDF "+i+"/"+chunks.size+" "+chunk)}

    }
}
