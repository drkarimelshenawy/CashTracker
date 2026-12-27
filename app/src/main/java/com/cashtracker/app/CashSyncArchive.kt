package com.cashtracker.app

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Saved records are synced; the active draft and local representative settings stay local.
 * Snapshots are staged and validated, and every remote apply leaves a recovery copy. */
internal object CashSyncArchive {
    private val sources=listOf("collections","receipts","invoice-photos","customers.json",PermanentDeletion.FILE,"sales")
    private fun valid(n:String)=DailySalesStore.isPath(n)||n==PermanentDeletion.FILE||n=="customers.json"||n.matches(Regex("collections/[A-Za-z0-9-]{1,80}\\.json"))||n.matches(Regex("(receipts|invoice-photos)/[A-Za-z0-9-]{1,80}/[a-f0-9]{64}\\.(jpg|png|webp|pdf)"))
    fun files(root:File):Map<String,File> = sources.flatMap{n->File(root,n).let{f->if(f.exists())f.walkTopDown().filter{it.isFile}.toList()else emptyList()}}.mapNotNull{f->
        val n=f.relativeTo(root).invariantSeparatorsPath
        if(n.endsWith(".tmp")||(n.startsWith("sales/")&&(n.endsWith(".bak")||n.endsWith(".new"))))null else {require(valid(n));require(f.canonicalPath.startsWith(root.canonicalPath+File.separator));n to f}
    }.toMap().toSortedMap()
    fun digest(f:File,algorithm:String="SHA-256"):String{
        val md=MessageDigest.getInstance(algorithm);f.inputStream().use{i->val b=ByteArray(65536);while(true){val n=i.read(b);if(n<0)break;md.update(b,0,n)}}
        return md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
    fun hash(root:File):String{
        val md=MessageDigest.getInstance("SHA-256")
        files(root).forEach{(n,f)->md.update((n+"\u0000"+digest(f)+"\n").toByteArray(Charsets.UTF_8))}
        return md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
    fun snapshot(c:Context,dest:File):String=synchronized(CashDataLock.lock){
        recover(c)
        PermanentDeletion.scrub(c.filesDir)
        DailySalesStore.recoverFiles(c.filesDir)
        val fs=files(c.filesDir);RemittanceReceiptValidation.validate(c.filesDir,fs.filterKeys{it.startsWith("collections/")}.values.map{CollectionStore.decode(JSONObject(it.readText()))});require(fs.size<=10000&&fs.values.sumOf{it.length()}<=512L*1024*1024)
        fs.filterKeys{DailySalesStore.isPath(it)}.forEach{(n,f)->DailySalesStore.validateFile(n,f)}
        val before=hash(c.filesDir);write(c.filesDir,dest,CashVault.ownerKey(c));check(before==hash(c.filesDir));before
    }
    fun write(root:File,zip:File,owner:String?=null){
        ZipOutputStream(zip.outputStream()).use{o->
            o.putNextEntry(ZipEntry("cashtracker-version.txt"));o.write("CashTracker backup schema 1".toByteArray());o.closeEntry()
            if(owner!=null){o.putNextEntry(ZipEntry(CashVault.OWNER_ENTRY));o.write(owner.toByteArray(Charsets.UTF_8));o.closeEntry()}
            files(root).forEach{(n,f)->require(f.length()<=32L*1024*1024);o.putNextEntry(ZipEntry(n));f.inputStream().use{it.copyTo(o)};o.closeEntry()}
        }
    }
    fun unpack(zip:File,stage:File,context:Context?=null){
        val seen=mutableSetOf<String>();var sum=0L
        ZipInputStream(zip.inputStream()).use{i->while(true){
            val entry=i.nextEntry?:break;val n=entry.name
            require(!entry.isDirectory&&seen.add(n)&&seen.size<=10002&&(n=="cashtracker-version.txt"||n==CashVault.OWNER_ENTRY||valid(n)))
            val f=File(stage,n);require(f.canonicalPath.startsWith(stage.canonicalPath+File.separator));f.parentFile?.mkdirs()
            f.outputStream().use{o->val b=ByteArray(32768);var size=0L;while(true){val r=i.read(b);if(r<0)break;size+=r;sum+=r;require(size<=32L*1024*1024&&sum<=512L*1024*1024);o.write(b,0,r)}};i.closeEntry()
        }}
        require(File(stage,"cashtracker-version.txt").readText()=="CashTracker backup schema 1")
        if(context!=null)CashVault.verifyArchiveOwner(context,File(stage,CashVault.OWNER_ENTRY).takeIf{it.isFile}?.let{require(it.length()==64L);it.readText()},trustedLegacy=true)
        val sheets=mutableListOf<com.cashtracker.app.domain.CollectionSheet>()
        files(stage).forEach{(n,f)->when{
            DailySalesStore.isPath(n)->DailySalesStore.validateFile(n,f)
            n==PermanentDeletion.FILE->DeletedIds.parse(JSONObject(f.readText()))
            n=="customers.json"->{val a=JSONArray(f.readText());val ids=mutableSetOf<String>();for(i in 0 until a.length()){val j=a.getJSONObject(i);require(ids.add(j.getString("id")));require(j.getString("name").isNotBlank());j.getString("code")}}
            n.startsWith("collections/")->{val s=CollectionStore.decode(JSONObject(f.readText()));require(s.id+".json"==f.name);sheets.add(s)}
            else->{require(f.length()>0&&digest(f)==f.nameWithoutExtension);if(n.startsWith("invoice-photos/")){require(f.extension!="pdf");val o=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true};android.graphics.BitmapFactory.decodeFile(f.path,o);require(o.outWidth>0&&o.outHeight>0)}}
        }}
        RemittanceReceiptValidation.validate(stage,sheets)
        val markers=PermanentDeletion.read(stage)
        require(sheets.all{markers.filter(it)==it})
        val customers=File(stage,"customers.json")
        if(customers.exists()){val a=JSONArray(customers.readText());require(PermanentDeletion.filterCatalog(a,markers).length()==a.length())}
        require(files(stage).keys.none{n->val parts=n.split('/');n in markers.invoicePhotoPaths||parts.size>=3&&((parts[0]=="receipts"&&parts[1] in markers.payments)||(parts[0]=="invoice-photos"&&parts[1] in markers.invoices))})
        val numbers=sheets.map{collectionNumberKey(it.number)}.filter{it.isNotBlank()};require(numbers.size==numbers.distinct().size)
    }
    private fun copyAtomic(from:File,to:File){to.parentFile?.mkdirs();val atomic=AtomicFile(to);val out=atomic.startWrite();try{from.inputStream().use{it.copyTo(out)};atomic.finishWrite(out)}catch(e:Exception){atomic.failWrite(out);throw e}}
    private fun replace(root:File,stage:File){
        val markers=PermanentDeletion.read(root)+PermanentDeletion.read(stage)
        val next=files(stage);val old=files(root)
        next.filterKeys{it!=PermanentDeletion.FILE}.forEach{(n,f)->val target=File(root,n);if(!target.exists()||digest(target)!=digest(f))copyAtomic(f,target)}
        (old.keys-next.keys-PermanentDeletion.FILE).forEach{n->check(File(root,n).delete())}
        PermanentDeletion.persist(root,markers)
        PermanentDeletion.scrub(root,markers)
    }
    fun recover(c:Context)=synchronized(CashDataLock.lock){
        val journal=File(c.filesDir,"ct-sync-rollback");val ready=File(journal,"ready")
        if(ready.exists()){replace(c.filesDir,File(journal,"old"));check(ready.delete())}
        if(journal.exists())journal.deleteRecursively()
        Unit
    }
    fun apply(c:Context,stage:File,expected:String,remoteHash:String)=synchronized(CashDataLock.lock){
        recover(c);require(hash(c.filesDir)==expected);require(hash(stage)==remoteHash)
        // An older client/archive cannot silently erase newly recorded sales.
        if(files(c.filesDir).keys.filter{DailySalesStore.isPath(it)}.any{!File(stage,it).isFile})throw CashStorageConflict()
        val localDeleted=PermanentDeletion.read(c.filesDir)
        val remoteDeleted=PermanentDeletion.read(stage)
        // A stale remote without all known markers must never replace local data.
        if(localDeleted+remoteDeleted!=remoteDeleted)throw CashStorageConflict()
        // Do not pull a change to the currently open saved sheet; the user can open a new sheet first.
        val draft=DraftStore(c).read()
        if(draft!=null){val n="collections/"+draft.sheet.id+".json";val before=File(c.filesDir,n);val after=File(stage,n)
            if(before.exists() && (!after.exists()||digest(before)!=digest(after))){
                val oldSheet=CollectionStore.decode(JSONObject(before.readText()))
                val filtered=remoteDeleted.filter(oldSheet)
                val newSheet=if(after.exists())CollectionStore.decode(JSONObject(after.readText()))else null
                val remittancesOnly=newSheet!=null && oldSheet.copy(remittances=emptyList())==newSheet.copy(remittances=emptyList())
                if(!remittancesOnly && (filtered==oldSheet || (filtered==null && after.exists()) ||
                    (filtered!=null && (newSheet==null||filtered!=newSheet))))throw CashStorageConflict()
            }
            if(!before.exists()&&after.exists())throw CashStorageConflict()
        }
        val journal=File(c.filesDir,"ct-sync-rollback");val old=File(journal,"old");check(old.mkdirs())
        files(c.filesDir).forEach{(n,f)->copyAtomic(f,File(old,n))}
        val recovery=File(c.filesDir,"ct-sync-recovery").apply{mkdirs()};val rescue=File(recovery,"before-"+System.currentTimeMillis()+".zip")
        write(old,rescue);File(journal,"ready").writeText("1")
        try{replace(c.filesDir,stage);if(PermanentDeletion.read(c.filesDir)==remoteDeleted)check(hash(c.filesDir)==remoteHash);check(File(journal,"ready").delete());journal.deleteRecursively();PermanentDeletion.scrubArchives(c.filesDir)}
        catch(e:Exception){recover(c);throw e}
        recovery.listFiles().orEmpty().sortedByDescending{it.lastModified()}.drop(7).forEach{it.delete()}
    }
}
