package com.cashtracker.app

import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.*
import com.cashtracker.app.domain.CollectionSheet
import java.io.OutputStream
import java.io.File

/** Explicit options for manually requested exports; automatic archives retain the unsigned default. */
data class CollectionOutputOptions(val signaturePng:ByteArray?=null,val closeBlankRows:Boolean=false,val invoicePhotos:List<Pair<String,File>> = emptyList())

object CollectionSheetPdf {
    const val ROWS = MediterraneoTemplate.ROWS

    /** Validate against the pinned account and exclude deleted/replaced attachments at export time. */
    internal fun checkManualAttachments(context:android.content.Context,sheet:CollectionSheet,options:CollectionOutputOptions){
        CashVault.checkActive(context)
        if(options.invoicePhotos.isNotEmpty()){
            val store=ReceiptStore(context,invoicePhotos=true)
            val allowed=sheet.invoices.flatMap{store.list(it.id)}.toSet()
            require(options.invoicePhotos.all{it.second in allowed&&it.second.isFile}){"Invoice photo is no longer available"}
        }
    }

    /** Both export and Android print must use the actual bundled company logo and print fonts. */
    fun write(context: android.content.Context, sheet: CollectionSheet, output: OutputStream, receipts: List<Pair<String, File>> = emptyList(), remittanceReceipts:List<Pair<String,File>> = emptyList(), options:CollectionOutputOptions = CollectionOutputOptions()) {
        checkManualAttachments(context,sheet,options)
        val logo = requireNotNull(BitmapFactory.decodeResource(context.resources, R.drawable.mediterraneo_logo)) { "Company logo missing" }
        var signature:Bitmap?=null
        try {
            signature=options.signaturePng?.let{requireNotNull(BitmapFactory.decodeByteArray(it,0,it.size)){"Signature image invalid"}}
            writeForm(sheet, output, logo, context.resources.getFont(R.font.noto_sans_arabic_regular), context.resources.getFont(R.font.noto_sans_arabic_bold), receipts,remittanceReceipts,signature,options.closeBlankRows,options.invoicePhotos)
        } finally { signature?.recycle();logo.recycle() }
    }

    /** Ignore transparent/near-white margins when aligning the uploaded ink to the signature rule. */
    private fun signatureInkBounds(bitmap:Bitmap):Rect?{
        var left=bitmap.width;var top=bitmap.height;var right=-1;var bottom=-1
        val row=IntArray(bitmap.width)
        for(y in 0 until bitmap.height){
            bitmap.getPixels(row,0,bitmap.width,0,y,bitmap.width,1)
            for(x in row.indices){
                val pixel=row[x]
                if(Color.alpha(pixel)>32&&minOf(Color.red(pixel),Color.green(pixel),Color.blue(pixel))<235){
                    left=minOf(left,x);top=minOf(top,y);right=maxOf(right,x);bottom=maxOf(bottom,y)
                }
            }
        }
        return if(right>=left&&bottom>=top)Rect(left,top,right+1,bottom+1) else null
    }

    private fun writeForm(sheet: CollectionSheet, output: OutputStream, logo: Bitmap, regular: Typeface, bold: Typeface, receipts: List<Pair<String, File>>,remittanceReceipts:List<Pair<String,File>>,signature:Bitmap?,closeBlankRows:Boolean,invoicePhotos:List<Pair<String,File>>) {
        val pages = sheet.pages(ROWS-1) // reserve last existing row, never change A4 table geometry
        val doc = PdfDocument()
        val t = MediterraneoTemplate
        try {
            pages.forEachIndexed { index, rows ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
                val c = page.canvas
                c.drawColor(Color.WHITE)
                c.scale(595f / 210f, 842f / 297f)
                c.translate(0f, MediterraneoTemplate.CONTENT_SHIFT_Y)
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; strokeWidth = .28f }
                fun line(x: Float, y: Float, x2: Float, y2: Float) { c.drawLine(x,y,x2,y2,p) }
                fun text(value: String, left: Float, top: Float, width: Float, height: Float, size: Float = 3.7f, strong: Boolean = false,
                         align: Layout.Alignment = Layout.Alignment.ALIGN_CENTER, maxLines: Int = 1, direction: TextDirectionHeuristic = TextDirectionHeuristics.FIRSTSTRONG_RTL) {
                    if(value.isEmpty())return
                    c.save()
                    c.clipRect(left,top,left+width,top+height)
                    c.translate(left,top); c.scale(.1f,.1f)
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.BLACK; textSize=size*10; typeface=if(strong)bold else regular }
                    val w=(width*10).toInt().coerceAtLeast(1)
                    val h=height*10
                    fun layout()=StaticLayout.Builder.obtain(value,0,value.length,tp,w)
                        .setAlignment(align).setTextDirection(direction)
                        .setIncludePad(false).build()
                    var l=layout()
                    while((l.lineCount>maxLines||l.height>h)&&tp.textSize>22f){tp.textSize-=1f;l=layout()}
                    require(l.lineCount<=maxLines&&l.height<=h){"Text exceeds print cell"}
                    c.translate(0f,(h-l.height)/2f);l.draw(c);c.restore()
                }

                // Crop only the white margins of the exact owner-supplied logo.
                // Source logo is an untouched 1536 x 1086 WebP; aspect ratio is retained.
                val src=Rect(286,425,1250,666)
                require(logo.width==1536&&logo.height==1086){"Unexpected company logo dimensions"}
                val logoLeft=134.5f
                val logoRight=194.5f
                val logoTop=25.5f
                val logoHeight=(logoRight-logoLeft)*src.height()/src.width()
                c.drawBitmap(logo,src,RectF(logoLeft,logoTop,logoRight,logoTop+logoHeight),Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))

                val embedded=remittanceReceipts.firstOrNull().takeIf{index==0}
                if(embedded!=null){
                    val bitmap=ReceiptPreview.render(embedded.second,0)
                    try{
                        val left=15f;val right=64f;val top=15f;val bottom=79f
                        val scale=minOf((right-left)/bitmap.width,(bottom-top)/bitmap.height)
                        val w=bitmap.width*scale;val h=bitmap.height*scale
                        c.drawBitmap(bitmap,null,RectF(left+(right-left-w)/2,top+(bottom-top-h)/2,left+(right-left+w)/2,top+(bottom-top+h)/2),Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                    }finally{bitmap.recycle()}
                }
                text((if(remittanceReceipts.isNotEmpty())"كشف توريد نقدية رقم " else "كشف تحصيل نقدية رقم ")+sheet.number.ifBlank{"................"},if(embedded!=null)70f else 43f,43.3f,if(embedded!=null)70f else 124f,9f,4.6f,true)
                text("كود المندوب: "+sheet.agentCode.ifBlank{"................"},100f,54.8f,94.5f,7.6f,3.8f,false,Layout.Alignment.ALIGN_NORMAL)
                text("الاسم: "+sheet.agentName.ifBlank{"........................"},100f,62.4f,94.5f,7.6f,3.8f,false,Layout.Alignment.ALIGN_NORMAL)
                val date=sheet.date.format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy",java.util.Locale.ROOT))
                text("التاريخ:",180f,70f,14.5f,7.6f,3.8f,false,Layout.Alignment.ALIGN_NORMAL)
                text(date,126f,70f,53.5f,7.6f,3.8f,false,Layout.Alignment.ALIGN_OPPOSITE,1,TextDirectionHeuristics.LTR)
                if(pages.size>1)text((index+1).toString()+" / "+pages.size,if(embedded!=null)70f else 15f,63f,30f,7f,3.3f)

                val xs=t.columns()
                val top=t.TOP
                val header=t.HEADER
                val rowHeight=t.ROW_HEIGHT
                val bottom=t.BOTTOM
                xs.forEach{line(it,top,it,bottom)}
                line(xs.first(),top,xs.last(),top)
                line(xs.first(),top+header,xs.last(),top+header)
                val headers=listOf("ملاحظات","السداد","قيمة الفاتورة","رقم الفاتورة","اسم العميل","م")
                headers.forEachIndexed{i,v->text(v,xs[i]+.6f,top,xs[i+1]-xs[i]-1.2f,header,3.8f,true)}
                repeat(ROWS){r->
                    val y=top+header+r*rowHeight
                    if(r>0){
                        p.color=Color.rgb(166,166,166);p.strokeWidth=.14f
                        p.pathEffect=DashPathEffect(floatArrayOf(.55f,.55f),0f)
                        line(xs.first(),y,xs.last(),y)
                        p.pathEffect=null;p.color=Color.BLACK;p.strokeWidth=.28f
                    }
                    if(index==pages.lastIndex&&r==ROWS-1){
                        val shade=Paint().apply{color=Color.rgb(239,239,239)}
                        c.drawRect(xs.first()+.15f,y+.15f,xs.last()-.15f,y+rowHeight-.15f,shade)
                        xs.forEach{line(it,y,it,y+rowHeight)}
                        line(xs.first(),y,xs.last(),y)
                        text("إجمالي التحصيل",xs[4]+.6f,y,xs[5]-xs[4]-1.2f,rowHeight,3.8f,true)
                        text(sheet.paid.toPlainString(),xs[1]+.6f,y,xs[2]-xs[1]-1.2f,rowHeight,3.8f,true)
                    }
                    val invoice=rows.getOrNull(r)
                    if(invoice!=null){
                        val values=listOf(printedInvoiceNotes(invoice.notes,invoice.amount,invoice.paid),invoice.paid.toPlainString(),invoice.amount.toPlainString(),invoice.number,invoice.customer.name,(index*(ROWS-1)+r+1).toString())
                        values.forEachIndexed{i,v->text(v,xs[i]+.6f,y,xs[i+1]-xs[i]-1.2f,rowHeight,3.8f,false,Layout.Alignment.ALIGN_CENTER,if(i==0||i==4)2 else 1)}
                    }
                }
                // A closing stroke occupies ONLY the unused table body. Neither invoice rows nor the total row are crossed.
                if(closeBlankRows){
                    val blankTop=top+header+rows.size*rowHeight
                    val blankBottom=if(index==pages.lastIndex)top+header+(ROWS-1)*rowHeight else bottom
                    if(blankBottom-blankTop>1.8f){
                        val closing=Paint(Paint.ANTI_ALIAS_FLAG).apply{
                            color=Color.rgb(119,119,119);strokeWidth=.32f
                            style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
                        }
                        val left=xs.first()+2f;val right=xs.last()-2f
                        val start=blankTop+1.1f;val end=blankBottom-1.1f
                        if(end>start){
                            fun x(f:Float)=left+(right-left)*f
                            fun y(f:Float)=start+(end-start)*f
                            val curve=Path().apply{
                                moveTo(x(1f),y(0f))
                                cubicTo(x(.62f),y(.06f),x(.35f),y(.20f),x(.40f),y(.28f))
                                cubicTo(x(.45f),y(.36f),x(.75f),y(.34f),x(.71f),y(.49f))
                                cubicTo(x(.67f),y(.64f),x(.29f),y(.92f),x(0f),y(1f))
                            }
                            c.save();c.clipRect(xs.first()+.5f,blankTop+.5f,xs.last()-.5f,blankBottom-.5f)
                            c.drawPath(curve,closing);c.restore()
                        }
                    }
                }
                line(xs.first(),bottom,xs.last(),bottom)
                text("توقيع مشرف المبيعات",139f,253.4f,55.5f,8f,3.8f,false,Layout.Alignment.ALIGN_NORMAL)
                text("حسابات العملاء",16f,270.5f,43f,8f,3.8f)
                text("توقيع المندوب",83.5f,270.5f,43f,8f,3.8f)
                text("توقيع المستلم",150f,270.5f,43f,8f,3.8f)
                p.color=Color.rgb(130,130,130);p.strokeWidth=.17f
                line(20f,283.2f,55f,283.2f)
                line(87.5f,283.2f,122.5f,283.2f)
                line(154f,283.2f,189f,283.2f)
                // Use the actual owner-uploaded signature under the representative label only.
                if(signature!=null){
                    val left=87.5f;val right=122.5f;val sigTop=278.5f;val baseline=283.2f
                    val ink=signatureInkBounds(signature)
                    if(ink!=null){
                        val scale=minOf((right-left)/ink.width(),(baseline-sigTop)/ink.height())
                        val w=ink.width()*scale;val h=ink.height()*scale
                        c.drawBitmap(signature,ink,RectF((left+right-w)/2,baseline-h,(left+right+w)/2,baseline),Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                    }
                }
                doc.finishPage(page)
            }
            var pageNumber = pages.size
            val annex=invoicePhotos.map{Triple("صورة فاتورة",it.first,it.second)}+receipts.map{Triple("إيصال تحصيل",it.first,it.second)}+
                remittanceReceipts.drop(1).map{Triple("وصل توريد",it.first,it.second)}
            annex.forEach { (kind,label, file) ->
                val count = ReceiptPreview.pageCount(file)
                repeat(count) { index ->
                    val bitmap = ReceiptPreview.render(file,index)
                    try {
                        val page = doc.startPage(PdfDocument.PageInfo.Builder(595,842,++pageNumber).create())
                        val canvas = page.canvas
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14f; color = Color.BLACK; typeface=regular }
                        val heading = kind+" — " + label + " (" + (index+1) + "/" + count + ")"
                        val layout = StaticLayout.Builder.obtain(heading,0,heading.length,title,535)
                            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
                        canvas.save(); canvas.translate(30f,25f); layout.draw(canvas); canvas.restore()
                        val top = 35f + layout.height
                        val scale = minOf(535f/bitmap.width,(812f-top)/bitmap.height)
                        val w = bitmap.width*scale; val h = bitmap.height*scale
                        canvas.drawBitmap(bitmap,null,RectF((595f-w)/2,top,(595f+w)/2,top+h),paint)
                        doc.finishPage(page)
                    } finally { bitmap.recycle() }
                }
            }
            doc.writeTo(output)
        } finally { doc.close() }
    }
}
