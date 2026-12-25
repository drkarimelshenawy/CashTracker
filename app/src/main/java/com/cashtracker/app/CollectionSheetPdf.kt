package com.cashtracker.app

import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.*
import com.cashtracker.app.domain.CollectionSheet
import java.io.OutputStream

object CollectionSheetPdf {
    const val ROWS = 20
    fun write(sheet: CollectionSheet, output: OutputStream, logo: Bitmap? = null) {
        val pages = sheet.pages(ROWS)
        PdfDocument().use { doc ->
            pages.forEachIndexed { index, rows ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
                val c = page.canvas
                c.scale(595f / 210f, 842f / 297f)
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; strokeWidth = .22f }
                fun line(x: Float, y: Float, x2: Float, y2: Float) { c.drawLine(x,y,x2,y2,p) }
                fun text(value: String, left: Float, top: Float, width: Float, height: Float, size: Float = 3.3f) {
                    c.save()
                    c.clipRect(left,top,left+width,top+height)
                    // Render at a larger logical resolution for reliable Arabic shaping.
                    c.translate(left,top); c.scale(.1f,.1f)
                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = size*10; typeface = Typeface.DEFAULT }
                    val w = (width*10).toInt().coerceAtLeast(1)
                    val h = height*10
                    fun layout() = StaticLayout.Builder.obtain(value,0,value.length,tp,w)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER).setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
                        .setIncludePad(false).build()
                    var l = layout()
                    while ((l.lineCount > 1 || l.height > h) && tp.textSize > 18f) { tp.textSize -= 1; l = layout() }
                    require(l.lineCount <= 1 && l.height <= h) { "Text exceeds print cell: " + value.take(20) }
                    c.translate(0f,(h-l.height)/2f); l.draw(c); c.restore()
                }
                if (logo != null) c.drawBitmap(logo,null,RectF(132f,25f,194f,43f),p)
                else text("Mediterraneo",132f,25f,62f,13f,6f)
                text("كشف توريد نقدية رقم " + sheet.number,45f,44f,120f,8f,4f)
                text("كود المندوب: " + sheet.agentCode,100f,55f,94f,7f)
                text("الاسم: " + sheet.agentName,100f,63f,94f,7f)
                text("التاريخ: " + sheet.date,100f,71f,94f,7f)
                text((index+1).toString() + " / " + pages.size,16f,63f,35f,7f)
                val xs = floatArrayOf(15f,69f,95f,120f,145f,185f,195f)
                val top = 80f; val header = 11f; val rowHeight = 8f
                val bottom = top+header+ROWS*rowHeight
                xs.forEach { line(it,top,it,bottom) }
                line(xs.first(),top,xs.last(),top)
                line(xs.first(),top+header,xs.last(),top+header)
                val headers = listOf("الملاحظات","السداد","قيمة الفاتورة","رقم الفاتورة","اسم العميل","م")
                headers.forEachIndexed { i,v -> text(v,xs[i]+.5f,top,xs[i+1]-xs[i]-1f,header) }
                repeat(ROWS) { r ->
                    val y = top+header+r*rowHeight
                    if(r>0) {
                        p.pathEffect = DashPathEffect(floatArrayOf(.6f,.7f),0f)
                        line(xs.first(),y,xs.last(),y); p.pathEffect = null
                    }
                    val invoice = rows.getOrNull(r)
                    val values = if(invoice == null) listOf("","","","","",(r+1).toString()) else listOf(
                        invoice.statusArabic + if(invoice.notes.isBlank()) "" else " - "+invoice.notes,
                        invoice.paid.toPlainString(),invoice.amount.toPlainString(),invoice.number,invoice.customer.name,(r+1).toString())
                    values.forEachIndexed { i,v -> text(v,xs[i]+.5f,y,xs[i+1]-xs[i]-1f,rowHeight) }
                }
                line(xs.first(),bottom,xs.last(),bottom)
                text("توقيع مشرف المبيعات",145f,253f,50f,8f)
                text("حسابات العملاء",15f,271f,50f,8f)
                text("توقيع المندوب",80f,271f,50f,8f)
                text("توقيع المستلم",145f,271f,50f,8f)
                doc.finishPage(page)
            }
            doc.writeTo(output)
        }
    }
}
