package com.cashtracker.app

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID
import com.cashtracker.app.DailySalesPolicy.Product
import com.cashtracker.app.DailySalesPolicy.Category

internal data class SalesReportRow(val product:Product,val quarters:Int)
internal data class DailySalesReport(
    val agentName:String,val agentCode:String,val date:LocalDate,
    val rows:List<SalesReportRow>,val revision:String?
){
    val soldCount get()=rows.count{it.quarters>0}
}

/** Independent from invoices, collections, receipts and remittances.
 * A daily report captures the product name, group and unit at the time of recording.
 * Catalog edits or deletions never modify historical reports.
 */
internal class DailySalesStore(private val context:Context) {
    private val root=context.filesDir

    fun catalog():List<Product> = synchronized(CashDataLock.lock){
        CashVault.checkActive(context)
        val f=File(root,CATALOG)
        if(!exists(f))emptyList() else decodeCatalog(read(f))
    }

    /** Seed the shipped company template only for an uninitialized account workspace.
     * A saved empty/custom catalog is intentional and must not be replaced. */
    fun catalogOrInitialize():List<Product> = synchronized(CashDataLock.lock){
        CashVault.checkActive(context)
        val file=File(root,CATALOG)
        if(exists(file))return@synchronized decodeCatalog(read(file))
        val initial=DailySalesCatalog.companyTemplate()
        val encoded=encodeCatalog(initial)
        decodeCatalog(encoded)
        write(file,encoded)
        runCatching{CashSyncPrefs.queue(context)}
        initial
    }

    fun saveCatalog(products:List<Product>,expected:List<Product>) = synchronized(CashDataLock.lock){
        CashVault.checkActive(context)
        val latest=catalog()
        if(encodeCatalog(latest).toString()!=encodeCatalog(expected).toString())throw CashStorageConflict()
        val file=File(root,CATALOG)
        val numbers=if(exists(file))decodeCustomNumbers(read(file))else emptyMap()
        val json=encodeCatalog(products).put("productNumbers",JSONObject(numbers))
        decodeCatalog(json)
        write(file,json)
        runCatching{CashSyncPrefs.queue(context)}
    }

    /** Persistent per-account numbers for user-added items. Company numbers 1–86 stay reserved.
     * Keep numbers assigned to removed products as well, so reopening history or deleting a
     * product cannot move another product to a previously used number.
     */
    fun productNumbers():Map<String,Int> = synchronized(CashDataLock.lock){
        CashVault.checkActive(context)
        val file=File(root,CATALOG)
        if(!exists(file))catalogOrInitialize()
        val json=read(file)
        val custom=decodeCustomNumbers(json).toMutableMap()
        val ids=(decodeCatalog(json).map{it.id}+reports().flatMap{r->r.rows.map{it.product.id}}).distinct()
        var last=custom.values.maxOrNull()?:86
        val before=custom.size
        ids.forEach{id->
            if(DailySalesPolicy.companyNumber(id)==null&&id !in custom){
                check(last<Int.MAX_VALUE)
                custom[id]=++last
            }
        }
        if(custom.size!=before){
            json.put("productNumbers",JSONObject(custom))
            decodeCustomNumbers(json)
            write(file,json)
            runCatching{CashSyncPrefs.queue(context)}
        }
        val numbers=DailySalesCatalog.companyTemplate().associate{it.id to requireNotNull(DailySalesPolicy.companyNumber(it.id))}
        numbers+custom
    }

    fun reports():List<DailySalesReport> = synchronized(CashDataLock.lock){
        CashVault.checkActive(context)
        val dir=File(root,"sales/reports")
        dir.listFiles().orEmpty().map{it.name.removeSuffix(".bak")}.filter{it.matches(FILE_NAME)}.distinct().map{n->
            val f=File(dir,n)
            decodeReport(read(f)).also{require(fileName(it.agentCode,it.date)==n)}
        }.sortedByDescending{it.date}
    }

    fun open(agentName:String,agentCode:String,date:LocalDate):DailySalesReport = synchronized(CashDataLock.lock){
        CashVault.checkActive(context)
        require(agentName.isNotBlank()&&agentCode.isNotBlank())
        val f=reportFile(agentCode,date)
        val current=if(exists(f))decodeReport(read(f))else null
        // Keep every saved row, even after the catalog changes. Only append newly added
        // products to today's sheet; do not replace an old row's identity or unit.
        if(current!=null){
            require(current.agentCode==agentCode&&current.date==date)
            if(date!=LocalDate.now())current else {
                val existing=current.rows.map{it.product.id}.toSet()
                current.copy(rows=current.rows+catalog().filter{it.id !in existing}.map{SalesReportRow(it,0)})
            }
        }else DailySalesReport(agentName,agentCode,date,catalog().map{SalesReportRow(it,0)},null)
    }

    fun save(report:DailySalesReport):DailySalesReport = synchronized(CashDataLock.lock){
        CashVault.checkActive(context)
        val f=reportFile(report.agentCode,report.date)
        val current=if(exists(f))decodeReport(read(f))else null
        if(current?.revision!=report.revision)throw CashStorageConflict()
        // Existing item snapshots are immutable; only quantities and newly appended rows may change.
        if(current!=null){
            require(current.agentName==report.agentName&&current.agentCode==report.agentCode&&current.date==report.date)
            val next=report.rows.associateBy{it.product.id}
            require(current.rows.all{old->next[old.product.id]?.let{encodeProduct(it.product).toString()==encodeProduct(old.product).toString()}==true})
        }
        val saved=report.copy(revision=UUID.randomUUID().toString())
        val encoded=encodeReport(saved)
        decodeReport(encoded)
        write(f,encoded)
        runCatching{CashSyncPrefs.queue(context)}
        saved
    }

    private fun reportFile(agentCode:String,date:LocalDate)=File(root,"sales/reports/"+fileName(agentCode,date))

    companion object {
        const val CATALOG="sales/catalog.json"
        private val FILE_NAME=Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}-[a-f0-9]{64}\\.json")
        private const val SCHEMA=1
        fun isPath(name:String)=name==CATALOG||name.startsWith("sales/reports/")&&name.removePrefix("sales/reports/").matches(FILE_NAME)
        fun validateFile(name:String,file:File){
            require(isPath(name)&&file.length() in 1..(8L*1024*1024))
            val json=JSONObject(file.readText())
            if(name==CATALOG){decodeCatalog(json);decodeCustomNumbers(json)} else {
                val report=decodeReport(json)
                require(name=="sales/reports/"+fileName(report.agentCode,report.date))
            }
        }
        fun recoverFiles(root:File){
            val catalog=File(root,CATALOG)
            if(exists(catalog))read(catalog)
            val dir=File(root,"sales/reports")
            dir.listFiles().orEmpty().map{it.name.removeSuffix(".bak")}.filter{it.matches(FILE_NAME)}.distinct().forEach{
                val f=File(dir,it);if(exists(f))read(f)
            }
        }
        private fun exists(file:File)=file.exists()||File(file.path+".bak").exists()
        private fun read(file:File):JSONObject=AtomicFile(file).openRead().bufferedReader(Charsets.UTF_8).use{JSONObject(it.readText())}
        private fun write(file:File,json:JSONObject){
            file.parentFile?.mkdirs()
            val atomic=AtomicFile(file)
            val stream=atomic.startWrite()
            try{stream.write(json.toString().toByteArray(Charsets.UTF_8));atomic.finishWrite(stream)}
            catch(e:Exception){atomic.failWrite(stream);throw e}
        }
        private fun fileName(code:String,date:LocalDate):String {
            require(code.isNotBlank()&&code.length<=80&&date.year in 1900..9999)
            val hash=MessageDigest.getInstance("SHA-256").digest(code.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}
            return "$date-$hash.json"
        }
        private fun exactInt(j:JSONObject,key:String):Int {
            val x=j.get(key)
            require(x is Int||x is Long)
            val n=(x as Number).toLong()
            require(n in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())
            return n.toInt()
        }
        private fun encodeProduct(p:Product)=JSONObject().put("id",p.id).put("name",p.name).put("brand",p.brand).put("category",p.category.name).put("printGroup",p.printGroup).put("caseConfiguration",p.caseConfiguration)
        private fun decodeProduct(j:JSONObject)=Product(j.getString("id"),j.getString("name"),j.getString("brand"),Category.valueOf(j.getString("category")),j.getString("printGroup"),j.getString("caseConfiguration"))
        private fun encodeCatalog(products:List<Product>)=JSONObject().put("schema",SCHEMA).put("products",JSONArray().apply{products.forEach{put(encodeProduct(it))}})
        private fun decodeCustomNumbers(j:JSONObject):Map<String,Int>{
            if(!j.has("productNumbers"))return emptyMap()
            val numbers=j.getJSONObject("productNumbers")
            val result=mutableMapOf<String,Int>()
            val keys=numbers.keys()
            while(keys.hasNext()){
                val id=keys.next()
                require(id.matches(Regex("[A-Za-z0-9-]{1,80}"))&&DailySalesPolicy.companyNumber(id)==null)
                val number=exactInt(numbers,id)
                require(number>86)
                result[id]=number
            }
            require(result.values.toSet().size==result.size)
            return result
        }
        private fun decodeCatalog(j:JSONObject):List<Product>{
            require(exactInt(j,"schema")==SCHEMA)
            val a=j.getJSONArray("products");require(a.length()<=2000)
            val rows=(0 until a.length()).map{decodeProduct(a.getJSONObject(it))}
            require(rows.map{it.id}.toSet().size==rows.size)
            return rows
        }
        private fun encodeReport(r:DailySalesReport)=JSONObject().put("schema",SCHEMA).put("agentName",r.agentName).put("agentCode",r.agentCode).put("date",r.date.toString()).put("revision",r.revision).put("rows",JSONArray().apply{r.rows.forEach{put(JSONObject().put("product",encodeProduct(it.product)).put("quarters",it.quarters))}})
        private fun decodeReport(j:JSONObject):DailySalesReport{
            require(exactInt(j,"schema")==SCHEMA)
            val name=j.getString("agentName");val code=j.getString("agentCode");val date=LocalDate.parse(j.getString("date"))
            require(name.isNotBlank()&&name.length<=120)
            fileName(code,date)
            val revision=j.getString("revision");require(UUID.fromString(revision).toString()==revision)
            val a=j.getJSONArray("rows");require(a.length()<=4000)
            val rows=(0 until a.length()).map{
                val row=a.getJSONObject(it);val p=decodeProduct(row.getJSONObject("product"));val q=exactInt(row,"quarters")
                require(DailySalesPolicy.valid(p.category,q));SalesReportRow(p,q)
            }
            require(rows.map{it.product.id}.toSet().size==rows.size)
            return DailySalesReport(name,code,date,rows,revision)
        }
    }
}
