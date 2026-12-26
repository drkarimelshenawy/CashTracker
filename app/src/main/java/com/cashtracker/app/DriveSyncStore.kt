package com.cashtracker.app

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject

/** Immutable revisions use CashTracker-only Drive appProperties, not HatchTracker folders. */
internal class DriveSyncStore(private val c:Context,private val account:GoogleAccountSession.Account,private var token:String){
    data class Revision(val id:String,val revision:String,val parent:String,val hash:String,val encrypted:Boolean,val md5:String,val deletionHash:String="")
    private val api="https://www.googleapis.com/drive/v3"
    private fun enc(s:String)=URLEncoder.encode(s,"UTF-8")
    private fun active(){check(GoogleAccountSession.current(c)?.uid==account.uid&&CashSyncPrefs.linked(c))}
    private fun connection(url:String,method:String="GET"):HttpURLConnection {active();return (URL(url).openConnection() as HttpURLConnection).apply{
        requestMethod=method;instanceFollowRedirects=false;connectTimeout=20000;readTimeout=60000;setRequestProperty("Authorization","Bearer "+token)
    }}
    private fun checkResponse(h:HttpURLConnection){val code=h.responseCode;if(code !in 200..299)throw StorageReliability.error(code,h.errorStream?.bufferedReader()?.use{it.readText().take(16000)}.orEmpty())}
    private fun json(h:HttpURLConnection):JSONObject=try{checkResponse(h);JSONObject(h.inputStream.bufferedReader().use{it.readText()})}finally{h.disconnect()}
    fun verifyAccount(){val actual=json(connection(api+"/about?fields=user(emailAddress)")).getJSONObject("user").getString("emailAddress");if(!actual.equals(account.email,true))throw DriveAccountMismatch()}
    private fun renew(){token=DriveAuthorization.renew(c,account,token);verifyAccount()}
    fun revisions():List<Revision> = DriveRecovery.execute(::renew){
        val q="trashed = false and appProperties has { key='ctKind' and value='syncRevisionV1' }"
        val all=mutableListOf<Revision>();var page=""
        do{
            val result=json(connection(api+"/files?q="+enc(q)+"&fields=nextPageToken,files(id,appProperties,md5Checksum)&pageSize=100"+if(page.isEmpty())"" else "&pageToken="+enc(page)))
            val rows=result.getJSONArray("files")
            for(i in 0 until rows.length()){
                val f=rows.getJSONObject(i);val p=f.getJSONObject("appProperties")
                val rev=Revision(f.getString("id"),p.getString("ctRev"),p.getString("ctParent"),p.getString("ctHash"),p.getString("ctEncrypted")=="true",f.getString("md5Checksum"),p.optString("ctDeleted"))
                require(rev.revision.matches(Regex("[a-f0-9-]{36}"))&&rev.hash.matches(Regex("[a-f0-9]{64}"))&&rev.md5.matches(Regex("[a-f0-9]{32}"))&&rev.parent.let{it.isEmpty()||it.matches(Regex("[a-f0-9-]{36}"))})
                all.add(rev);require(all.size<=10000)
            };page=result.optString("nextPageToken")
        }while(page.isNotBlank())
        all.groupBy{it.revision}.values.map{same->val first=same.first();require(same.all{it.hash==first.hash&&it.parent==first.parent&&it.encrypted==first.encrypted&&it.deletionHash==first.deletionHash});first}
    }
    fun publish(file:File,revision:String,parent:String,hash:String,encrypted:Boolean,deletionHash:String=""):Revision{
        active(); val boundary="ct-"+java.util.UUID.randomUUID()
        val props=JSONObject().put("ctKind","syncRevisionV1").put("ctRev",revision).put("ctParent",parent).put("ctHash",hash).put("ctEncrypted",encrypted.toString()).put("ctDeleted",deletionHash)
        val meta=JSONObject().put("name","CashTracker-sync-"+revision+if(encrypted)".ctbackup" else ".zip").put("appProperties",props)
        val h=connection("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,md5Checksum","POST")
        h.doOutput=true;h.setChunkedStreamingMode(32768);h.setRequestProperty("Content-Type","multipart/related; boundary="+boundary)
        try{
            h.outputStream.use{o->o.write(("--"+boundary+"\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"+meta+"\r\n--"+boundary+"\r\nContent-Type: application/octet-stream\r\n\r\n").toByteArray());file.inputStream().use{it.copyTo(o)};o.write(("\r\n--"+boundary+"--\r\n").toByteArray())}
            val result=json(h);val md5=result.getString("md5Checksum");require(md5==CashSyncArchive.digest(file,"MD5"))
            return Revision(result.getString("id"),revision,parent,hash,encrypted,md5,deletionHash)
        }finally{h.disconnect()}
    }
    fun purgeOlderDeletionRevisions(keep:Revision) {
        if(keep.deletionHash.isBlank())return
        val history=revisions()
        val parents=history.map{it.parent}.filter{it.isNotBlank()}.toSet()
        require(history.filter{it.revision !in parents}.singleOrNull()?.revision==keep.revision)
        // Only prune ancestors of this confirmed head, never a competing branch.
        val byRev=history.associateBy{it.revision}
        val chain=mutableListOf<Revision>();var parent=keep.parent
        while(parent.isNotBlank()){
            val r=byRev[parent]?:break
            require(chain.none{it.revision==r.revision});chain.add(r);parent=r.parent
        }
        chain.asReversed().filter{it.deletionHash!=keep.deletionHash}.forEach{r->
            // Before each removal, stop if another device introduced a divergent head.
            val current=revisions();val ps=current.map{it.parent}.toSet()
            require(current.filter{it.revision !in ps}.singleOrNull()?.revision==keep.revision)
            val q="appProperties has { key='ctKind' and value='syncRevisionV1' } and appProperties has { key='ctRev' and value='${r.revision}' }"
            var page=""
            do{
                val result=json(connection(api+"/files?q="+enc(q)+"&fields=nextPageToken,files(id)&pageSize=100"+if(page.isBlank())"" else "&pageToken="+enc(page)))
                val rows=result.getJSONArray("files")
                for(i in 0 until rows.length()){
                    val id=rows.getJSONObject(i).getString("id");require(id.matches(Regex("[A-Za-z0-9_-]+")))
                    val h=connection(api+"/files/"+id,"DELETE")
                    try{if(h.responseCode!=404)checkResponse(h)}finally{h.disconnect()}
                }
                page=result.optString("nextPageToken")
            }while(page.isNotBlank())
        }
    }
    fun download(r:Revision,file:File)=DriveRecovery.execute(::renew){
        require(r.id.matches(Regex("[A-Za-z0-9_-]+")));val h=connection(api+"/files/"+r.id+"?alt=media")
        try{checkResponse(h);h.inputStream.use{i->file.outputStream().use{o->val b=ByteArray(32768);var total=0L;while(true){val n=i.read(b);if(n<0)break;total+=n;require(total<=540L*1024*1024);o.write(b,0,n)}}}
            require(CashSyncArchive.digest(file,"MD5")==r.md5)
        }finally{h.disconnect()}
    }
}
