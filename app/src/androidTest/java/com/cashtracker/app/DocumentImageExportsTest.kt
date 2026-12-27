package com.cashtracker.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import com.cashtracker.app.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

class DocumentImageExportsTest {
    @Test fun collectionInvoicePhotoIsOptionalAnnexAndCannotExportAfterRemoval(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"document-export-"+UUID.randomUUID()).apply{mkdirs()}
        val context=licensedStorageFixture(base,root)
        try{
            val invoice=Invoice(customer=Customer(name="عميل"),number="12",amount=BigDecimal("100"),payments=listOf(Payment(amount=BigDecimal("10"),method=PaymentMethod.CASH)))
            val sheet=CollectionSheet(number="1",agentName="مندوب",agentCode="1",date=LocalDate.now(),invoices=listOf(invoice))
            val folder=File(context.filesDir,"invoice-photos/"+invoice.id).apply{mkdirs()}
            val photo=File(folder,"sample.png")
            val bmp=Bitmap.createBitmap(120,80,Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.RED)
            photo.outputStream().use{assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,it))}
            bmp.recycle()
            val plain=CollectionImageExport.prepare(context,sheet,emptyList(),emptyList(),CollectionOutputOptions())
            val withPhoto=CollectionImageExport.prepare(context,sheet,emptyList(),emptyList(),CollectionOutputOptions(closeBlankRows=true,invoicePhotos=listOf("فاتورة 12" to photo)))
            try{
                assertEquals(1,plain.pages);assertEquals(2,withPhoto.pages)
                val page=ReceiptPreview.render(withPhoto.pdf,1)
                try{assertEquals(Color.RED,page.getPixel(page.width/2,page.height/3))}finally{page.recycle()}
                assertTrue(photo.delete())
                assertTrue(runCatching{withPhoto.checkAllowed()}.isFailure)
            }finally{plain.dispose();withPhoto.dispose()}
            assertEquals(BigDecimal("10"),sheet.paid)
        }finally{root.deleteRecursively()}
    }
    @Test fun salesExportsUseAllPdfPagesAndSignatureIsOptional(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"sales-export-"+UUID.randomUUID()).apply{mkdirs()}
        val context=licensedStorageFixture(base,root)
        try{
            val rows=DailySalesCatalog.companyTemplate().map{SalesReportRow(it,0)}
            val report=DailySalesReport("مندوب","1",LocalDate.now(),rows,null)
            val bmp=Bitmap.createBitmap(120,30,Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.BLUE)
            val sig=ByteArrayOutputStream().also{assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,it))}.toByteArray()
            bmp.recycle()
            val unsigned=CollectionImageExport.prepareSales(context,report,null)
            val signed=CollectionImageExport.prepareSales(context,report,sig)
            try{
                assertEquals(2,unsigned.pages);assertEquals(2,signed.pages)
                repeat(signed.pages){i->
                    val bytes=ByteArrayOutputStream().also{CollectionImageExport.writePage(signed.pdf,i,it,72)}.toByteArray()
                    val png=requireNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size))
                    try{
                        assertEquals(595,png.width);assertEquals(842,png.height)
                        if(i==signed.pages-1)assertEquals(Color.BLUE,png.getPixel(84,810))
                        PdfRenderer(ParcelFileDescriptor.open(signed.pdf,ParcelFileDescriptor.MODE_READ_ONLY)).use{r->r.openPage(i).use{page->
                            val expected=Bitmap.createBitmap(595,842,Bitmap.Config.ARGB_8888)
                            try{expected.eraseColor(Color.WHITE);page.render(expected,null,null,PdfRenderer.Page.RENDER_MODE_FOR_PRINT);assertTrue(expected.sameAs(png))}
                            finally{expected.recycle()}
                        }}
                    }finally{png.recycle()}
                }
            }finally{signed.dispose();unsigned.dispose()}
        }finally{root.deleteRecursively()}
    }
}
