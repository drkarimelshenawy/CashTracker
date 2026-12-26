package com.cashtracker.app

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream
import com.cashtracker.app.DailySalesPolicy.Product
import com.cashtracker.app.DailySalesPolicy.Category

/** Import a catalog only; sales/financial data and Excel formulas are never executed. */
internal object DailySalesImport {
    private const val LIMIT=8*1024*1024
    private fun readBounded(input:InputStream,limit:Int):ByteArray{
        val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192)
        while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=limit);out.write(buf,0,n)}
        return out.toByteArray()
    }
    fun products(input:InputStream):List<Product>{
        val bytes=readBounded(input,LIMIT)
        val rows=if(bytes.size>=4&&bytes[0]==80.toByte()&&bytes[1]==75.toByte())xlsx(bytes)
            else csv(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
        require(rows.isNotEmpty())
        fun key(value:String)=value.trim().lowercase().replace(Regex("[ _-]+"),"")
        val header=rows.first().map(::key)
        fun index(vararg names:String)=header.indexOfFirst{it in names.map(::key)}
        val name=index("اسم الصنف","الصنف","item name","name")
        val categoryIndex=index("الفئة","التصنيف","category")
        val brand=index("العلامة","العلامة التجارية","brand")
        val config=index("تكوين العبوة","case configuration","عدد العبوات")
        require(name>=0&&categoryIndex>=0){"يجب أن يحتوي الملف على اسم الصنف والتصنيف"}
        fun parseCategory(raw:String)=when(key(raw)){
            "بقوليات","pulses"->Category.PULSES
            "توابل","spices"->Category.SPICES
            "أرز","ارز","rice"->Category.RICE
            "دقيقوسكر","دقيق","سكر","flour_sugar","floursugar"->Category.FLOUR_SUGAR
            "عبواتكبيرة","شكاير","شيكارة","largesacks"->Category.LARGE_SACKS
            else->throw IllegalArgumentException("تصنيف غير معروف: "+raw.take(50))
        }
        val result=rows.drop(1).filter{row->row.any{it.isNotBlank()}}.map{row->
            fun cell(i:Int)=row.getOrNull(i).orEmpty().trim()
            val cat=parseCategory(cell(categoryIndex))
            Product(UUID.randomUUID().toString(),cell(name),cell(brand),cat,cat.label,cell(config))
        }
        require(result.size in 1..2000)
        require(result.map{it.name.trim()}.distinct().size==result.size){"أسماء أصناف مكررة"}
        return result
    }
    private fun csv(text:String):List<List<String>>{
        val separator=if((text.lineSequence().firstOrNull()?.count{it==';'}?:0) > (text.lineSequence().firstOrNull()?.count{it==','}?:0))';' else ','
        val rows=mutableListOf<List<String>>();var row=mutableListOf<String>();val cell=StringBuilder();var quote=false;var i=0
        fun field(){row.add(cell.toString());cell.setLength(0);require(row.size<=100)}
        fun endRow(){field();rows.add(row);row=mutableListOf();require(rows.size<=2001)}
        while(i<text.length){
            val c=text[i++]
            when{
                c=='"'&&quote&&i<text.length&&text[i]=='"'->{cell.append('"');i++}
                c=='"'->{quote=!quote}
                !quote&&c==separator->field()
                !quote&&(c=='\n'||c=='\r')->{if(c=='\r'&&i<text.length&&text[i]=='\n')i++;endRow()}
                else->cell.append(c)
            };require(cell.length<=1024)
        }
        require(!quote)
        if(cell.isNotEmpty()||row.isNotEmpty())endRow()
        return rows
    }
    private fun parser(bytes:ByteArray):XmlPullParser{
        val p=Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false)
        p.setInput(ByteArrayInputStream(bytes),"UTF-8")
        return p
    }
    private fun xlsx(bytes:ByteArray):List<List<String>>{
        var sheet:ByteArray?=null;var shared:ByteArray?=null;var unpacked=0
        ZipInputStream(ByteArrayInputStream(bytes)).use{zip->
            var entries=0
            while(true){
                val e=zip.nextEntry?:break;require(++entries<=500)
                // Bound decompression for all entries, never extract arbitrary ZIP paths.
                val contents=readBounded(zip,LIMIT-unpacked);unpacked+=contents.size
                when(e.name){
                    "xl/worksheets/sheet1.xml"->{require(sheet==null);sheet=contents}
                    "xl/sharedStrings.xml"->{require(shared==null);shared=contents}
                }
                zip.closeEntry()
            }
        }
        val strings=mutableListOf<String>()
        shared?.let{raw->
            val p=parser(raw);var s:StringBuilder?=null;var ev=p.eventType
            while(ev!=XmlPullParser.END_DOCUMENT){
                if(ev==XmlPullParser.START_TAG&&p.name=="si")s=StringBuilder()
                if(ev==XmlPullParser.START_TAG&&p.name=="t"&&s!=null)s.append(p.nextText())
                if(ev==XmlPullParser.END_TAG&&p.name=="si"){strings.add(checkNotNull(s).toString());require(strings.size<=200000);s=null}
                ev=p.next()
            }
        }
        val p=parser(requireNotNull(sheet){"ملف Excel لا يحتوي على الورقة الأولى"})
        val rows=mutableListOf<List<String>>();var row=mutableMapOf<Int,String>()
        var col=0;var type="";var value="";var cell=false;var formula=false;var ev=p.eventType
        while(ev!=XmlPullParser.END_DOCUMENT){
            if(ev==XmlPullParser.START_TAG){
                when(p.name){
                    "row"->row=mutableMapOf()
                    "c"->{cell=true;formula=false;value="";type=p.getAttributeValue(null,"t").orEmpty()
                        val ref=p.getAttributeValue(null,"r").orEmpty();val letters=ref.takeWhile{it in 'A'..'Z'};require(letters.isNotEmpty()&&letters.length<=3)
                        col=letters.fold(0){a,ch->a*26+(ch-'A'+1)}-1;require(col in 0..99)}
                    "f"->if(cell)formula=true
                    "v","t"->if(cell){value+=p.nextText();require(value.length<=1024)}
                }
            }else if(ev==XmlPullParser.END_TAG){
                when(p.name){
                    "c"->{if(!formula)row[col]=if(type=="s")strings[value.toInt()]else value;cell=false}
                    "row"->{if(row.isNotEmpty()){rows.add((0..row.keys.max()).map{row[it].orEmpty()});require(rows.size<=2001)}}
                }
            }
            ev=p.next()
        }
        return rows
    }
}
