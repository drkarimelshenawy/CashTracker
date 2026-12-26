package com.cashtracker.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import java.io.File
import java.io.OutputStream
import com.cashtracker.app.DailySalesPolicy

/** Separate A4 sales report; never reuses or changes the financial collection PDF. */
internal object DailySalesPdf {
    private sealed interface Row {
        data class Header(val group:String):Row
        data class Item(val row:SalesReportRow):Row
    }
    private fun pages(rows:List<SalesReportRow>):List<List<Row>>{
        if(rows.isEmpty())return listOf(emptyList())
        val pages=mutableListOf<List<Row>>();var current=mutableListOf<Row>();var lastGroup:String?=null
        rows.forEach { item ->
            val group=item.product.printGroup.ifBlank{item.product.category.label}
            // Reserve the header with at least one item. Repeat group headings on new pages.
            if(current.size+(if(group==lastGroup)1 else 2)>49){pages.add(current);current=mutableListOf();lastGroup=null}
            if(group!=lastGroup){current.add(Row.Header(group));lastGroup=group}
            current.add(Row.Item(item))
        }
        if(current.isNotEmpty())pages.add(current)
        return pages
    }
    fun write(context:Context,report:DailySalesReport,output:OutputStream){
        val regular=context.resources.getFont(R.font.noto_sans_arabic_regular)
        val bold=context.resources.getFont(R.font.noto_sans_arabic_bold)
        val document=PdfDocument()
        try{
            val pages=pages(report.rows)
            pages.forEachIndexed { index,rows ->
                val page=document.startPage(PdfDocument.PageInfo.Builder(595,842,index+1).create())
                val canvas=page.canvas;canvas.drawColor(Color.WHITE)
                val line=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.BLACK;strokeWidth=.65f}
                fun drawText(value:String,left:Float,top:Float,width:Float,height:Float,rtl:Boolean=true,strong:Boolean=false,size:Float=10f){
                    if(value.isEmpty())return
                    val p=TextPaint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.BLACK;textSize=size;typeface=if(strong)bold else regular}
                    fun layout()=StaticLayout.Builder.obtain(value,0,value.length,p,width.toInt().coerceAtLeast(1))
                        .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false)
                        .setTextDirection(if(rtl)TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.LTR).build()
                    var l=layout()
                    while((l.lineCount>1||l.height>height)&&p.textSize>6f){p.textSize-=.5f;l=layout()}
                    require(l.lineCount==1&&l.height<=height){"Sales text too long for A4"}
                    canvas.save();canvas.clipRect(left,top,left+width,top+height)
                    canvas.translate(left,top+(height-l.height)/2);l.draw(canvas);canvas.restore()
                }
                val xs=floatArrayOf(24f,310f,375f,482f,571f)
                drawText("Daily Sales Report",24f,20f,547f,22f,false,true,14f)
                drawText("Sales Rep: "+report.agentName,27f,45f,320f,18f,true)
                drawText("Code: "+report.agentCode,352f,45f,216f,18f,true)
                drawText("Date: "+report.date,27f,64f,330f,18f,false)
                drawText("${index+1} / ${pages.size}",495f,64f,72f,18f,false)
                var y=87f;val h=14.6f
                fun header(){
                    canvas.drawRect(xs.first(),y,xs.last(),y+h,Paint().apply{color=Color.rgb(237,237,237)})
                    listOf("Item name","Unit","Case configuration","Sales").forEachIndexed{i,t->drawText(t,xs[i]+2,y,xs[i+1]-xs[i]-4,h,false,true,8.5f)}
                    canvas.drawLine(xs.first(),y,xs.last(),y,line);y+=h
                }
                rows.forEach { row -> when(row){
                    is Row.Header->{
                        header()
                        // Keep the original repeating four-column headings.
                    }
                    is Row.Item->{
                        canvas.drawLine(xs.first(),y,xs.last(),y,line)
                        val item=row.row;val p=item.product
                        listOf(p.name,p.unit().label,p.caseConfiguration,if(item.quarters==0)"" else DailySalesPolicy.decimal(item.quarters)).forEachIndexed{i,t->
                            drawText(t,xs[i]+3,y,xs[i+1]-xs[i]-6,h,i!=3,false,9.2f)
                        }
                        y+=h
                    }
                }}
                if(rows.isEmpty())header()
                canvas.drawLine(xs.first(),y,xs.last(),y,line)
                xs.forEach{canvas.drawLine(it,87f,it,y,line)}
                document.finishPage(page)
            }
            document.writeTo(output)
        }finally{document.close()}
    }
    fun print(context:Context,report:DailySalesReport){
        val f=File.createTempFile("sales-", ".pdf",context.cacheDir)
        try{
            f.outputStream().use{write(context,report,it)}
            val count=ReceiptPreview.pageCount(f)
            val manager=context.getSystemService(Context.PRINT_SERVICE) as PrintManager
            manager.print("CashTracker Sales",object:PrintDocumentAdapter(){
                override fun onLayout(oldAttributes:PrintAttributes?,newAttributes:PrintAttributes,cancellationSignal:CancellationSignal,callback:LayoutResultCallback,extras:Bundle?){
                    if(cancellationSignal.isCanceled)callback.onLayoutCancelled()
                    else if(newAttributes.mediaSize!=PrintAttributes.MediaSize.ISO_A4)callback.onLayoutFailed("اختر A4 رأسي")
                    else callback.onLayoutFinished(PrintDocumentInfo.Builder("CashTracker-Sales.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(count).build(),oldAttributes!=newAttributes)
                }
                override fun onWrite(pages:Array<out PageRange>,destination:ParcelFileDescriptor,cancellationSignal:CancellationSignal,callback:WriteResultCallback){
                    try{
                        if(cancellationSignal.isCanceled){callback.onWriteCancelled();return}
                        if(!(0 until count).all{i->pages.any{i in it.start..it.end}}){callback.onWriteFailed("اختر جميع الصفحات");return}
                        ParcelFileDescriptor.AutoCloseOutputStream(destination).use{out->f.inputStream().use{it.copyTo(out)}}
                        if(cancellationSignal.isCanceled)callback.onWriteCancelled()else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    }catch(_:Exception){callback.onWriteFailed("تعذر طباعة كشف المبيعات")}
                }
                override fun onFinish(){f.delete()}
            },PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).setMinMargins(PrintAttributes.Margins.NO_MARGINS).build())
        }catch(e:Exception){f.delete();throw e}
    }
}
