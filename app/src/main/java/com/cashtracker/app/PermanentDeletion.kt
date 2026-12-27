package com.cashtracker.app

import android.content.Context
import android.util.AtomicFile
import com.cashtracker.app.domain.CollectionSheet
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/** Non-restorable identity markers only: no amounts, dates, notes, customer details or attachments. */
internal data class DeletedIds(
    val sheets:Set<String> = emptySet(),
    val invoices:Set<String> = emptySet(),
    val payments:Set<String> = emptySet(),
    val affectedSheets:Set<String> = emptySet(),
    val catalogCustomers:Set<String> = emptySet(),
    val invoicePhotoPaths:Set<String> = emptySet()
) {
    init { require((sheets+invoices+payments+affectedSheets+catalogCustomers).all{CashPdfExportPolicy.validSheetId(it)}); require(invoicePhotoPaths.all(::validInvoicePhotoPath)) }
    operator fun plus(other:DeletedIds)=DeletedIds(sheets+other.sheets,invoices+other.invoices,payments+other.payments,affectedSheets+other.affectedSheets,catalogCustomers+other.catalogCustomers,invoicePhotoPaths+other.invoicePhotoPaths)
    fun filter(sheet:CollectionSheet):CollectionSheet? = if(sheet.id in sheets)null else sheet.copy(
        invoices=sheet.invoices.filterNot{it.id in invoices}.map{it.copy(payments=it.payments.filterNot{p->p.id in payments})},remittances=sheet.remittances.filterNot{it.id in payments})
    fun descendants(sheet:CollectionSheet):DeletedIds {
        val removed=sheet.invoices.filter{sheet.id in sheets||it.id in invoices}
        return copy(invoices=invoices+removed.map{it.id},payments=payments+removed.flatMap{it.payments}.map{it.id}+(if(sheet.id in sheets)sheet.remittances.map{it.id}else emptyList()))
    }
    fun json()=JSONObject().put("schema",1).put("sheets",JSONArray(sheets.sorted())).put("invoices",JSONArray(invoices.sorted()))
        .put("payments",JSONArray(payments.sorted())).put("affectedSheets",JSONArray(affectedSheets.sorted())).apply{if(catalogCustomers.isNotEmpty())put("catalogCustomers",JSONArray(catalogCustomers.sorted()));if(invoicePhotoPaths.isNotEmpty())put("invoicePhotoPaths",JSONArray(invoicePhotoPaths.sorted()))}
    companion object {
        fun validInvoicePhotoPath(path:String)=path.matches(Regex("invoice-photos/[A-Za-z0-9-]{1,80}/[a-f0-9]{64}\\.(jpg|png|webp)"))
        fun parse(j:JSONObject):DeletedIds {
            require(j.getInt("schema")==1)
            fun ids(key:String):Set<String> {
                val a=j.getJSONArray(key);require(a.length()<=300000)
                return (0 until a.length()).map{a.getString(it).also{id->require(CashPdfExportPolicy.validSheetId(id))}}.toSet()
            }
            val photoPaths=if(j.has("invoicePhotoPaths")){val a=j.getJSONArray("invoicePhotoPaths");require(a.length()<=300000);(0 until a.length()).map{a.getString(it).also{path->require(validInvoicePhotoPath(path))}}.toSet()}else emptySet()
            return DeletedIds(ids("sheets"),ids("invoices"),ids("payments"),ids("affectedSheets"),if(j.has("catalogCustomers"))ids("catalogCustomers")else emptySet(),photoPaths)
        }
    }
}

internal object PermanentDeletion {
    const val FILE="deleted-ids.json"
    fun read(root:File):DeletedIds = synchronized(CashDataLock.lock) {
        val f=AtomicFile(File(root,FILE))
        try{DeletedIds.parse(JSONObject(String(f.readFully(),Charsets.UTF_8)))}
        catch(e:java.io.FileNotFoundException){DeletedIds()}
    }
    fun persist(root:File,ids:DeletedIds) = synchronized(CashDataLock.lock) {
        if(ids==DeletedIds())return@synchronized
        val f=AtomicFile(File(root,FILE));val out=f.startWrite()
        try{out.write(ids.json().toString().toByteArray(Charsets.UTF_8));f.finishWrite(out)}
        catch(e:Exception){f.failWrite(out);throw e}
    }
    private fun decode(f:File)=CollectionStore.decode(JSONObject(String(AtomicFile(f).readFully(),Charsets.UTF_8)))
    private fun write(f:File,j:JSONObject) {
        val atomic=AtomicFile(f);val out=atomic.startWrite()
        try{out.write(j.toString().toByteArray(Charsets.UTF_8));atomic.finishWrite(out)}
        catch(e:Exception){atomic.failWrite(out);throw e}
    }
    private fun remove(f:File){if(f.exists())check(f.deleteRecursively())}
    internal fun filterCatalog(a:JSONArray,ids:DeletedIds):JSONArray=JSONArray().apply{
        for(i in 0 until a.length()){val j=a.getJSONObject(i);if(j.getString("id") !in ids.catalogCustomers)put(j)}
    }
    private fun scrubCatalog(root:File,ids:DeletedIds){
        if(ids.catalogCustomers.isEmpty())return
        val file=File(root,"customers.json")
        val atomic=AtomicFile(file)
        val before=try{JSONArray(String(atomic.readFully(),Charsets.UTF_8))}catch(_:java.io.FileNotFoundException){return}
        val after=filterCatalog(before,ids)
        if(before.length()!=after.length()){
            val out=atomic.startWrite()
            try{out.write(after.toString().toByteArray(Charsets.UTF_8));atomic.finishWrite(out)}
            catch(e:Exception){atomic.failWrite(out);throw e}
            remove(File(file.path+".bak"));remove(File(file.path+".new"))
        }
    }
    /** Idempotent: the marker is committed before removal, so interruption cannot restore records. */
    fun scrub(root:File,ids:DeletedIds=read(root)) {
        if(ids==DeletedIds())return
        val collections=File(root,"collections")
        val names=collections.listFiles().orEmpty().mapNotNull{f->
            f.name.removeSuffix(".bak").removeSuffix(".new").takeIf{it.endsWith(".json")}
        }.distinct()
        var expanded=ids
        val sheets=names.mapNotNull{n->
            val f=File(collections,n)
            if(!f.exists()&&!File(f.path+".bak").exists()){remove(File(f.path+".new"));null}
            else f to decode(f)
        }
        val draftFile=File(root,"active-draft.json")
        val draft=if(draftFile.exists()||File(draftFile.path+".bak").exists())
            JSONObject(String(AtomicFile(draftFile).readFully(),Charsets.UTF_8)) else null
        sheets.forEach{(_,s)->expanded=expanded.descendants(s)}
        draft?.let{expanded=expanded.descendants(CollectionStore.decode(it.getJSONObject("sheet")))}
        persist(root,expanded)
        sheets.forEach{(f,s)->
            val filtered=expanded.filter(s)
            if(filtered==null){AtomicFile(f).delete();remove(File(f.path+".bak"));remove(File(f.path+".new"));check(!f.exists())}
            else if(filtered!=s){write(f,CollectionStore.encode(filtered));remove(File(f.path+".bak"));remove(File(f.path+".new"))}
        }
        if(draft!=null){
            val original=CollectionStore.decode(draft.getJSONObject("sheet"));val filtered=expanded.filter(original)
            if(filtered==null){AtomicFile(draftFile).delete();remove(File(draftFile.path+".bak"));remove(File(draftFile.path+".new"));check(!draftFile.exists())}
            else if(filtered!=original){write(draftFile,draft.put("sheet",CollectionStore.encode(filtered)));remove(File(draftFile.path+".bak"));remove(File(draftFile.path+".new"))}
        }
        scrubCatalog(root,expanded)
        expanded.payments.forEach{remove(File(root,"receipts/$it"))}
        expanded.invoices.forEach{remove(File(root,"invoice-photos/$it"))}
        expanded.sheets.forEach{remove(File(root,"pending-invoice-photos/$it"))}
        expanded.invoicePhotoPaths.forEach{remove(File(root,it))}
    }
    /** Rewrite app-owned ZIP history in place without removing unrelated historical records. */
    fun scrubArchives(root:File) {
        val ids=read(root);if(ids==DeletedIds())return
        listOf("ct-auto-backups","ct-sync-recovery").forEach{dir->
            File(root,dir).listFiles().orEmpty().filter{it.isFile&&it.extension=="zip"}.forEach{zip->
                val temp=File(zip.parentFile,zip.name+".redacting")
                try{
                    ZipFile(zip).use{input->
                        val entries=input.entries().toList()
                        val existing=input.getEntry(FILE)?.let{entry->input.getInputStream(entry).use{DeletedIds.parse(JSONObject(it.bufferedReader().readText()))}}
                        if(existing!=null&&existing+ids==existing)return@use
                        var expanded=ids
                        val records=entries.filter{it.name.startsWith("collections/")&&it.name.endsWith(".json")||it.name=="active-draft.json"}
                            .associate{entry->entry.name to input.getInputStream(entry).use{JSONObject(it.bufferedReader().readText())}}
                        records.forEach{(n,j)->expanded=expanded.descendants(CollectionStore.decode(if(n=="active-draft.json")j.getJSONObject("sheet")else j))}
                        input.getEntry(FILE)?.let{entry->expanded+=input.getInputStream(entry).use{DeletedIds.parse(JSONObject(it.bufferedReader().readText()))}}
                        ZipOutputStream(temp.outputStream()).use{out->
                            entries.filterNot{it.name==FILE}.forEach entryLoop@{entry->
                                val n=entry.name;val parts=n.split('/')
                                if(n in expanded.invoicePhotoPaths)return@entryLoop
                                if(parts.size>=3&&((parts[0]=="receipts"&&parts[1] in expanded.payments)||(parts[0]=="invoice-photos"&&parts[1] in expanded.invoices)))return@entryLoop
                                val j=records[n]
                                if(n=="customers.json"&&expanded.catalogCustomers.isNotEmpty()){
                                    val before=input.getInputStream(entry).use{JSONArray(it.bufferedReader().readText())}
                                    out.putNextEntry(ZipEntry(n));out.write(filterCatalog(before,expanded).toString().toByteArray(Charsets.UTF_8));out.closeEntry()
                                }else if(j!=null){
                                    val draft=n=="active-draft.json";val s=CollectionStore.decode(if(draft)j.getJSONObject("sheet")else j)
                                    val filtered=expanded.filter(s)?:return@entryLoop
                                    out.putNextEntry(ZipEntry(n));out.write((if(draft)j.put("sheet",CollectionStore.encode(filtered))else CollectionStore.encode(filtered)).toString().toByteArray(Charsets.UTF_8));out.closeEntry()
                                }else{out.putNextEntry(ZipEntry(n));input.getInputStream(entry).use{it.copyTo(out)};out.closeEntry()}
                            }
                            out.putNextEntry(ZipEntry(FILE));out.write(expanded.json().toString().toByteArray(Charsets.UTF_8));out.closeEntry()
                        }
                    }
                    if(temp.exists())java.nio.file.Files.move(temp.toPath(),zip.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                }finally{remove(temp)}
            }
            File(root,dir).listFiles().orEmpty().filter{it.name.endsWith(".redacting")}.forEach(::remove)
        }
    }
    fun recover(c:Context)=synchronized(CashDataLock.lock){scrub(c.filesDir);scrubArchives(c.filesDir)}
    fun removeCustomerFromCatalog(c:Context,id:String)=synchronized(CashDataLock.lock){
        CashSyncArchive.recover(c)
        val marker=read(c.filesDir)+DeletedIds(catalogCustomers=setOf(id))
        persist(c.filesDir,marker);scrub(c.filesDir,marker);scrubArchives(c.filesDir)
        runCatching{CashSyncPrefs.queue(c)}
    }
    /** Payment markers also identify company receipt owners; never retain the deleted amount/image. */
    fun deleteRemittance(c:Context,sheet:CollectionSheet,id:String)=synchronized(CashDataLock.lock){
        require(sheet.remittances.any{it.id==id})
        CashSyncArchive.recover(c)
        val marker=read(c.filesDir)+DeletedIds(payments=setOf(id),affectedSheets=setOf(sheet.id))
        persist(c.filesDir,marker);scrub(c.filesDir,marker);scrubArchives(c.filesDir)
        c.cacheDir.listFiles().orEmpty().filter{it.name.startsWith("collection-")&&it.extension=="pdf"}.forEach(::remove)
        runCatching{CashSyncPrefs.queue(c)}
    }
    fun delete(c:Context,sheet:CollectionSheet,invoiceId:String?=null,paymentId:String?=null)=synchronized(CashDataLock.lock){
        CashSyncArchive.recover(c)
        val root=c.filesDir
        val target=if(invoiceId==null)DeletedIds(sheets=setOf(sheet.id),affectedSheets=setOf(sheet.id))
        else {
            val invoice=sheet.invoices.single{it.id==invoiceId}
            if(paymentId==null)DeletedIds(invoices=setOf(invoiceId),affectedSheets=setOf(sheet.id))
            else {require(invoice.payments.any{it.id==paymentId});DeletedIds(payments=setOf(paymentId),affectedSheets=setOf(sheet.id))}
        }
        val marker=read(root)+target.descendants(sheet)
        persist(root,marker);scrub(root,marker);scrubArchives(root)
        c.cacheDir.listFiles().orEmpty().filter{it.name.startsWith("collection-")&&it.extension=="pdf"}.forEach(::remove)
        runCatching{CashSyncPrefs.queue(c)}
    }
}
