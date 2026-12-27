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
    private fun pages(rows:List<SalesReportRow>,signed:Boolean):List<List<Row>>{
        if(rows.isEmpty())return listOf(emptyList())
        val pages=mutableListOf<List<Row>>();var current=mutableListOf<Row>();var lastGroup:String?=null
        val groups=rows.map{it.product.printGroup.ifBlank{it.product.category.label}}
        val singlePage=rows.size+1+groups.zipWithNext().count{(a,b)->a!=b}<=49
        rows.forEach { item ->
            val group=item.product.printGroup.ifBlank{item.product.category.label}
            // Reserve the header with at least one item. Repeat group headings on new pages.
            if(current.size+(if(group==lastGroup)1 else 2)>(if(signed&&(singlePage||pages.isNotEmpty()))46 else 49)){pages.add(current);current=mutableListOf();lastGroup=null}
            if(group!=lastGroup){current.add(Row.Header(group));lastGroup=group}
            current.add(Row.Item(item))
        }
        if(current.isNotEmpty())pages.add(current)
        return pages
    }
    fun write(context:Context,report:DailySalesReport,output:OutputStream,signaturePng:ByteArray?=null){
        CashVault.checkActive(context)
        val regular=context.resources.getFont(R.font.noto_sans_arabic_regular)
        val bold=context.resources.getFont(R.font.noto_sans_arabic_bold)
        val signature=signaturePng?.let{requireNotNull(android.graphics.BitmapFactory.decodeByteArray(it,0,it.size))}
        val document=PdfDocument()
        try{
            val pages=pages(report.rows,signature!=null)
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
                // Match the supplied paper: four left-to-right columns, plain grid,
                // Sales Rep / Date header on the first sheet, no decorative title.
                val xs=floatArrayOf(24f,309f,371f,486f,571f)
                var y=if(index==0)66f else 24f
                if(index==0){
                    val top=24f;val mid=45f
                    canvas.drawRect(xs.first(),top,xs.last(),y,line.apply{style=Paint.Style.STROKE})
                    line.style=Paint.Style.FILL
                    canvas.drawLine(xs[1],top,xs[1],y,line)
                    canvas.drawLine(xs.first(),mid,xs[1],mid,line)
                    drawText("Sales Rep :",xs.first()+2,top+1,72f,19f,false,false,10f)
                    drawText(report.agentName,xs.first()+78,top+1,xs[1]-xs.first()-82,19f,true,false,10f)
                    drawText("Date :",xs.first()+2,mid+1,62f,19f,false,false,10f)
                    drawText(report.date.toString(),xs.first()+70,mid+1,xs[1]-xs.first()-74,19f,false,false,10f)
                    drawText(report.agentCode,xs[1]+5,top+2,xs.last()-xs[1]-10,y-top-4,false,true,12f)
                }
                val h=if(index==0)15.1f else 16.2f
                fun borders(merged:Boolean=false){
                    canvas.drawLine(xs.first(),y,xs.last(),y,line)
                    val columns=if(merged)listOf(xs[0],xs[3],xs[4]) else xs.toList()
                    columns.forEach{canvas.drawLine(it,y,it,y+h,line)}
                }
                fun header(group:String){
                    val rice=group=="الأرز"
                    borders(rice)
                    canvas.drawRect(xs.first()+.4f,y+.4f,xs.last()-.4f,y+h-.4f,Paint().apply{color=Color.rgb(242,242,242)})
                    if(rice){
                        drawText("الأرز",xs[0]+2,y,xs[3]-xs[0]-4,h,true,true,10f)
                        drawText("Sales",xs[3]+2,y,xs[4]-xs[3]-4,h,false,true,9f)
                        canvas.drawLine(xs[3],y,xs[3],y+h,line)
                    }else{
                        listOf("Item name","Unit","Case configuration","Sales").forEachIndexed{i,t->drawText(t,xs[i]+2,y,xs[i+1]-xs[i]-4,h,false,true,9f)}
                        xs.drop(1).dropLast(1).forEach{canvas.drawLine(it,y,it,y+h,line)}
                    }
                    y+=h
                }
                rows.forEach { row -> when(row){
                    is Row.Header->header(row.group)
                    is Row.Item->{
                        borders()
                        val item=row.row;val p=item.product
                        listOf(p.name,p.unit().label,"",if(item.quarters==0)"" else DailySalesPolicy.decimal(item.quarters)).forEachIndexed{i,t->
                            drawText(t,xs[i]+3,y,xs[i+1]-xs[i]-6,h,i!=3,false,10f)
                        }
                        y+=h
                    }
                }}
                if(rows.isEmpty())header("")
                canvas.drawLine(xs.first(),y,xs.last(),y,line)
                if(signature!=null&&index==pages.lastIndex){
                    drawText("توقيع المندوب",24f,783f,120f,14f,true,false,9f)
                    val scale=minOf(112f/signature.width,26f/signature.height)
                    val w=signature.width*scale;val h=signature.height*scale
                    canvas.drawBitmap(signature,null,android.graphics.RectF(84f-w/2,798f,84f+w/2,798f+h),Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                }
                drawText("${index+1} / ${pages.size}",493f,824f,78f,13f,false,false,8f)
                document.finishPage(page)
            }
            document.writeTo(output)
        }finally{document.close();signature?.recycle()}
    }
    fun print(context:Context,report:DailySalesReport,signaturePng:ByteArray?=null){
        val f=File.createTempFile("sales-", ".pdf",context.cacheDir)
        try{
            f.outputStream().use{write(context,report,it,signaturePng)}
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
                        CashVault.checkActive(context)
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
