package com.cashtracker.app

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.cashtracker.app.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToInt

class CollectionPrintExtrasTest {
    @Test fun uploadedImageIsBoundToRepresentativeAndRemovable(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"signature-test-"+UUID.randomUUID()).apply{mkdirs()}
        val context=licensedStorageFixture(base,root)
        val input=File.createTempFile("signature-test-",".png",File(base.cacheDir,"receipt-camera").apply{mkdirs()})
        try{
            // A fictitious geometric mark, not anyone's real signature.
            val bitmap=Bitmap.createBitmap(200,80,Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawLine(5f,65f,190f,10f,Paint().apply{color=Color.BLUE;strokeWidth=8f})
            input.outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))};bitmap.recycle()
            val uri=FileProvider.getUriForFile(base,base.packageName+".receipts",input)
            val store=AgentSignatureStore(context)
            store.save("مندوب تجريبي","100",uri)
            val bytes=requireNotNull(store.matching("مندوب تجريبي","100"))
            assertTrue(bytes.size>0)
            assertNull(store.matching("مندوب آخر","100"))
            assertNull(store.matching("مندوب تجريبي","101"))
            store.clear("مندوب آخر","100")
            assertArrayEquals(bytes,store.matching("مندوب تجريبي","100"))
            store.clear("مندوب تجريبي","100")
            assertNull(store.matching("مندوب تجريبي","100"))
        }finally{input.delete();root.deleteRecursively()}
    }

    @Test fun closureAndSignatureStayOutsideEntriesAndTotalAndPngUsesSamePdf(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"extras-test-"+UUID.randomUUID()).apply{mkdirs()}
        val context=licensedStorageFixture(base,root)
        try{
            val invoice=Invoice(customer=Customer(name="عميل تجريبي"),number="520",amount=BigDecimal("500"),payments=listOf(Payment(amount=BigDecimal("200"),method=PaymentMethod.CASH)))
            val sheet=CollectionSheet(number="12",agentName="مندوب تجريبي",agentCode="100",date=LocalDate.of(2026,12,26),invoices=listOf(invoice))
            val picture=Bitmap.createBitmap(240,80,Bitmap.Config.ARGB_8888)
            Canvas(picture).drawLine(3f,75f,235f,5f,Paint().apply{color=Color.BLUE;strokeWidth=6f})
            val signature=ByteArrayOutputStream().also{picture.compress(Bitmap.CompressFormat.PNG,100,it)}.toByteArray()
            picture.recycle()
            val plain=File(root,"plain.pdf");val extras=File(root,"extras.pdf")
            plain.outputStream().use{CollectionSheetPdf.write(context,sheet,it)}
            extras.outputStream().use{CollectionSheetPdf.write(context,sheet,it,options=CollectionOutputOptions(signature,true))}
            fun render(file:File):Bitmap{
                PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)).use{r->
                    r.openPage(0).use{p->
                        return Bitmap.createBitmap(p.width,p.height,Bitmap.Config.ARGB_8888).apply{eraseColor(Color.WHITE);p.render(this,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)}
                    }
                }
            }
            val a=render(plain);val b=render(extras)
            try{
                fun px(mm:Float)=(mm*595/210).roundToInt()
                fun py(mm:Float)=((mm+MediterraneoTemplate.CONTENT_SHIFT_Y)*842/297).roundToInt()
                val blankStart=py(MediterraneoTemplate.TOP+MediterraneoTemplate.HEADER+MediterraneoTemplate.ROW_HEIGHT)
                val totalStart=py(MediterraneoTemplate.TOP+MediterraneoTemplate.HEADER+19*MediterraneoTemplate.ROW_HEIGHT)
                val totalBottom=py(MediterraneoTemplate.BOTTOM)
                var closurePixels=0;var signaturePixels=0;var curvedPixels=0;var lowestInk=-1
                for(y in 0 until a.height)for(x in 0 until a.width)if(a.getPixel(x,y)!=b.getPixel(x,y)){
                    val inClosure=y in blankStart until totalStart&&x in px(14.9f)..px(194.4f)
                    // Raster coverage uses floor/ceil of the fractional PDF coordinates, not rounded centers.
                    val sigTop=kotlin.math.floor((278.5f+MediterraneoTemplate.CONTENT_SHIFT_Y)*842/297).toInt()
                    val sigBottom=kotlin.math.ceil((283.2f+MediterraneoTemplate.CONTENT_SHIFT_Y)*842/297).toInt()
                    val sigLeft=kotlin.math.floor(87.5f*595/210).toInt()
                    val sigRight=kotlin.math.ceil(122.5f*595/210).toInt()
                    val inSignature=y in sigTop..sigBottom&&x in sigLeft..sigRight
                    assertTrue("Changed outside permitted regions at $x,$y",inClosure||inSignature)
                    if(inClosure){
                        closurePixels++
                        val straightX=px(192f)-(px(192f)-px(17f))*(y-blankStart).toFloat()/(totalStart-blankStart)
                        if(kotlin.math.abs(x-straightX)>20f)curvedPixels++
                    }else{
                        signaturePixels++
                        val pixel=b.getPixel(x,y)
                        if(Color.blue(pixel)>Color.red(pixel)+25)lowestInk=maxOf(lowestInk,y)
                    }
                }
                assertTrue(closurePixels>0);assertTrue(signaturePixels>0);assertTrue(curvedPixels>0)
                assertTrue("Signature ink rests on its rule",lowestInk in (py(283.2f)-3)..py(283.2f))
                // Check explicitly that the total row remains pixel-identical.
                for(y in totalStart+1 until totalBottom-1)for(x in px(14.9f)..px(194.4f))assertEquals(a.getPixel(x,y),b.getPixel(x,y))
                assertEquals(BigDecimal("200"),sheet.paid)
            }finally{a.recycle();b.recycle()}
            val png=File(root,"extras.png")
            png.outputStream().use{CollectionImageExport.writePage(extras,0,it)}
            val image=requireNotNull(BitmapFactory.decodeFile(png.path))
            try{
                assertEquals((595*300/72f).roundToInt(),image.width)
                assertEquals((842*300/72f).roundToInt(),image.height)
                PdfRenderer(ParcelFileDescriptor.open(extras,ParcelFileDescriptor.MODE_READ_ONLY)).use{r->r.openPage(0).use{page->
                    val expected=Bitmap.createBitmap(image.width,image.height,Bitmap.Config.ARGB_8888)
                    try{
                        expected.eraseColor(Color.WHITE)
                        val scale=android.graphics.Matrix().apply{setScale(image.width.toFloat()/page.width,image.height.toFloat()/page.height)}
                        page.render(expected,null,scale,PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        assertTrue(expected.sameAs(image))
                    }finally{expected.recycle()}
                }}
            }finally{image.recycle()}
            val multi=sheet.copy(invoices=(1..20).map{invoice.copy(id=UUID.randomUUID().toString(),number=it.toString())})
            val prepared=CollectionImageExport.prepare(context,multi,emptyList(),emptyList(),CollectionOutputOptions(signature,true))
            try{assertEquals(2,prepared.pages)}finally{prepared.dispose()}
        }finally{root.deleteRecursively()}
    }
}
