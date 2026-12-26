package com.cashtracker.app

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject

class DriveBackupStore(private val token: String,
    private val checkActive:()->Unit={},
    private val connect:(URL)->HttpURLConnection={it.openConnection() as HttpURLConnection}) {
    private val base = "https://www.googleapis.com/drive/v3"
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun request(url: String, method: String = "GET"): HttpURLConnection {
        checkActive()
        return connect(URL(url)).apply {
            requestMethod = method
            setRequestProperty("Authorization", "Bearer $token")
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = false
        }
    }
    private fun json(c: HttpURLConnection): JSONObject = try {
        val code=c.responseCode
        if(code !in 200..299)throw StorageReliability.error(code,c.errorStream?.bufferedReader()?.use{it.readText().take(16000)}.orEmpty())
        JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    } finally { c.disconnect() }
    private fun list(query: String,fields:String="id,name,createdTime"): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        var page = ""
        do {
            val response = json(request("$base/files?q=${enc(query)}&fields=nextPageToken,files($fields)&pageSize=100" +
                if (page.isBlank()) "" else "&pageToken=${enc(page)}"))
            val files = response.getJSONArray("files")
            for (i in 0 until files.length()) result.add(files.getJSONObject(i))
            page = response.optString("nextPageToken")
            require(result.size<=10000)
        } while (page.isNotBlank())
        return result
    }
    fun verifyAccount(email:String){require(json(request("$base/about?fields=user(emailAddress)")).getJSONObject("user").getString("emailAddress").equals(email,true)){"Google account mismatch"}}
    private fun folder(kind:String="backupFolderV1",name:String="CashTracker"): String {
        require(kind=="backupFolderV1"||kind==CashPdfExportPolicy.FOLDER_KIND)
        val query = "trashed = false and mimeType = 'application/vnd.google-apps.folder' and 'root' in parents and appProperties has { key='ctKind' and value='$kind' }"
        val found = list(query)
        require(found.size <= 1) { "Multiple CashTracker backup folders" }
        if (found.isNotEmpty()) return found.single().getString("id")
        val c = request("$base/files?fields=id", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        val meta = JSONObject().put("name",name).put("mimeType","application/vnd.google-apps.folder")
            .put("appProperties",JSONObject().put("ctKind",kind))
        c.outputStream.use { it.write(meta.toString().toByteArray()) }
        return json(c).getString("id").also{require(it.matches(Regex("[A-Za-z0-9_-]+")))}
    }
    fun upload(file: File): String {
        val type = BackupEnvelope.format(file)
        require(file.length() <= BackupEnvelope.MAX_BYTES)
        val parent = folder()
        val boundary = "ct-" + java.util.UUID.randomUUID()
        val meta = JSONObject().put("name","CashTracker-" + java.time.Instant.now().toString().replace(':','-') + type.extension)
            .put("parents",org.json.JSONArray().put(parent))
            .put("appProperties",JSONObject().put("ctKind",type.driveKind))
        val c = request("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id","POST")
        c.doOutput = true
        c.setChunkedStreamingMode(32768)
        c.setRequestProperty("Content-Type","multipart/related; boundary=$boundary")
        c.outputStream.use { out ->
            out.write(("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n").toByteArray())
            file.inputStream().use { it.copyTo(out) }
            out.write("\r\n--$boundary--\r\n".toByteArray())
        }
        return json(c).getString("id")
    }
    /** Upload only a user-selected PDF snapshot, not a restorable backup. Never overwrites a prior PDF. */
    fun uploadPdf(file:File,name:String):String {
        require(name.endsWith(".pdf")&&name.length<=128&&!name.contains('/')&&!name.contains('\\'))
        require(file.length() in 5L..BackupEnvelope.MAX_BYTES)
        require(java.io.DataInputStream(file.inputStream()).use{val magic=ByteArray(5);it.readFully(magic);magic.contentEquals("%PDF-".toByteArray())})
        val parent=folder(CashPdfExportPolicy.FOLDER_KIND,CashPdfExportPolicy.FOLDER_NAME)
        val boundary="ct-pdf-"+java.util.UUID.randomUUID()
        val meta=JSONObject().put("name",name).put("mimeType",CashPdfExportPolicy.MIME)
            .put("parents",org.json.JSONArray().put(parent))
            .put("appProperties",JSONObject().put("ctKind",CashPdfExportPolicy.FILE_KIND))
        val c=request("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id","POST")
        try{
            c.doOutput=true
            c.setChunkedStreamingMode(32768)
            c.setRequestProperty("Content-Type","multipart/related; boundary=$boundary")
            c.outputStream.use{out->
                out.write(("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$boundary\r\nContent-Type: application/pdf\r\n\r\n").toByteArray())
                file.inputStream().use{it.copyTo(out)}
                out.write("\r\n--$boundary--\r\n".toByteArray())
            }
            return json(c).getString("id").also{require(it.matches(Regex("[A-Za-z0-9_-]+")))}
        }finally{c.disconnect()}
    }
    /** Managed reports are keyed by the immutable local sheet ID, never by filename. */
    internal data class SyncedPdf(val id:String,val sheet:String,val hash:String,val md5:String,val actualMd5:String)
    internal fun pdfSyncFolder()=folder(CashPdfExportPolicy.FOLDER_KIND,CashPdfExportPolicy.FOLDER_NAME)
    internal fun syncedPdfs(parent:String):List<SyncedPdf>{
        require(parent.matches(Regex("[A-Za-z0-9_-]+")))
        // Lookup across the authorized Drive space so moving a managed report
        // outside its original folder cannot cause a second automatic copy.
        val q="trashed = false and appProperties has { key='ctKind' and value='${CashPdfExportPolicy.SYNC_KIND}' }"
        return list(q,"id,mimeType,appProperties,md5Checksum").map{
            require(it.getString("mimeType")==CashPdfExportPolicy.MIME)
            val props=it.getJSONObject("appProperties")
            SyncedPdf(it.getString("id"),props.getString("ctSheet"),props.getString("ctHash"),
                props.getString("ctPdfMd5"),it.optString("md5Checksum")).also{pdf->
                require(pdf.id.matches(Regex("[A-Za-z0-9_-]+"))&&CashPdfExportPolicy.validSheetId(pdf.sheet)&&CashPdfExportPolicy.validHash(pdf.hash)&&pdf.md5.matches(Regex("[a-f0-9]{32}")))
            }
        }
    }
    /** Permanently delete managed PDF files that predate deletion; manual exports remain user-owned. */
    internal fun purgeDeletedReports(snapshot:File,stillCurrent:()->Boolean){
        val valid=mutableMapOf<String,Set<String>>()
        val deleted=java.util.zip.ZipFile(snapshot).use{zip->
            val marker=zip.getEntry(PermanentDeletion.FILE)?:return
            val ids=zip.getInputStream(marker).use{DeletedIds.parse(JSONObject(it.bufferedReader().readText()))}
            val entries=zip.entries().toList()
            entries.filter{it.name.startsWith("collections/")&&it.name.endsWith(".json")}.forEach{entry->
                val bytes=zip.getInputStream(entry).use{it.readBytes()}
                val sheet=CollectionStore.decode(JSONObject(String(bytes,Charsets.UTF_8)))
                if(sheet.id in ids.affectedSheets){
                    val payments=sheet.invoices.flatMap{it.payments}.map{it.id}.toSet()
                    val paths=entries.map{it.name}.filter{n->n.startsWith("receipts/")&&n.split('/').getOrNull(1) in payments}
                    valid[sheet.id]=setOf(CashPdfExportPolicy.contentHash(bytes,emptyList(),false),CashPdfExportPolicy.contentHash(bytes,paths,true))
                }
            }
            ids
        }
        val q="appProperties has { key='ctKind' and value='${CashPdfExportPolicy.SYNC_KIND}' }"
        list(q,"id,appProperties").forEach{file->
            val props=file.getJSONObject("appProperties");val sheet=props.getString("ctSheet")
            if(sheet in deleted.affectedSheets&&props.getString("ctHash") !in valid[sheet].orEmpty()){
                val id=file.getString("id");require(id.matches(Regex("[A-Za-z0-9_-]+")))
                check(stillCurrent());val h=request("$base/files/$id","DELETE")
                try{val status=h.responseCode;if(status!=404&&status !in 200..299)throw StorageReliability.error(status,"")}finally{h.disconnect()}
            }
        }
    }
    internal fun generatePdfId():String = json(request("$base/files/generateIds?count=1&space=drive"))
        .getJSONArray("ids").getString(0).also{require(it.matches(Regex("[A-Za-z0-9_-]+")))}
    internal fun putSyncedPdf(file:File,name:String,parent:String,sheet:String,sourceHash:String,id:String,update:Boolean):SyncedPdf {
        require(name.endsWith(".pdf")&&name.length<=128&&!name.contains('/')&&!name.contains('\\'))
        require(CashPdfExportPolicy.validSheetId(sheet)&&CashPdfExportPolicy.validHash(sourceHash))
        require(parent.matches(Regex("[A-Za-z0-9_-]+"))&&id.matches(Regex("[A-Za-z0-9_-]+")))
        require(file.length() in 5L..BackupEnvelope.MAX_BYTES)
        require(java.io.DataInputStream(file.inputStream()).use{val magic=ByteArray(5);it.readFully(magic);magic.contentEquals("%PDF-".toByteArray())})
        val digest=java.security.MessageDigest.getInstance("MD5")
        file.inputStream().use{i->val b=ByteArray(32768);while(true){val n=i.read(b);if(n<0)break;digest.update(b,0,n)}}
        val md5=digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
        val props=JSONObject().put("ctKind",CashPdfExportPolicy.SYNC_KIND).put("ctSheet",sheet)
            .put("ctHash",sourceHash).put("ctPdfMd5",md5)
        val meta=JSONObject().put("name",name).put("mimeType",CashPdfExportPolicy.MIME).put("appProperties",props)
        if(!update)meta.put("id",id).put("parents",org.json.JSONArray().put(parent))
        val suffix=if(update)"/$id" else ""
        val c=request("https://www.googleapis.com/upload/drive/v3/files$suffix?uploadType=multipart&fields=id,md5Checksum","POST")
        val boundary="ct-sync-pdf-"+java.util.UUID.randomUUID()
        try{
            // Google Drive documents POST with X-HTTP-Method-Override for PATCH.
            // Default JVM HttpURLConnection does not support requestMethod PATCH.
            if(update)c.setRequestProperty("X-HTTP-Method-Override","PATCH")
            c.doOutput=true;c.setChunkedStreamingMode(32768)
            c.setRequestProperty("Content-Type","multipart/related; boundary=$boundary")
            checkActive()
            c.outputStream.use{out->
                out.write(("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$boundary\r\nContent-Type: application/pdf\r\n\r\n").toByteArray())
                file.inputStream().use{input->
                    val b=ByteArray(32768);while(true){checkActive();val n=input.read(b);if(n<0)break;out.write(b,0,n)}
                }
                out.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val response=json(c)
            require(response.getString("id")==id&&response.getString("md5Checksum")==md5)
            return SyncedPdf(id,sheet,sourceHash,md5,md5)
        }finally{c.disconnect()}
    }
    fun downloadLatest(destination: File) {
        val parent = folder()
        require(parent.matches(Regex("[A-Za-z0-9_-]+")))
        val files = list("trashed = false and '$parent' in parents and (appProperties has { key='ctKind' and value='encryptedBackupV1' } or appProperties has { key='ctKind' and value='plainBackupV1' })")
        val latest = files.maxByOrNull { it.optString("createdTime") } ?: error("No CashTracker backups")
        val id = latest.getString("id")
        require(id.matches(Regex("[A-Za-z0-9_-]+")))
        val c = request("$base/files/$id?alt=media")
        try {
            check(c.responseCode == 200) { "Drive HTTP ${c.responseCode}" }
            c.inputStream.use { input -> destination.outputStream().use { out ->
                val buffer = ByteArray(32768)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= 540L * 1024 * 1024)
                    out.write(buffer,0,n)
                }
            } }
        } finally { c.disconnect() }
    }
}
