package com.cashtracker.app

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject

class DriveBackupStore(private val token: String,
    private val connect:(URL)->HttpURLConnection={it.openConnection() as HttpURLConnection}) {
    private val base = "https://www.googleapis.com/drive/v3"
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun request(url: String, method: String = "GET"): HttpURLConnection =
        connect(URL(url)).apply {
            requestMethod = method
            setRequestProperty("Authorization", "Bearer $token")
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = false
        }
    private fun json(c: HttpURLConnection): JSONObject = try {
        check(c.responseCode in 200..299) { "Drive HTTP ${c.responseCode}" }
        JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    } finally { c.disconnect() }
    private fun list(query: String): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        var page = ""
        do {
            val response = json(request("$base/files?q=${enc(query)}&fields=nextPageToken,files(id,name,createdTime)&pageSize=100" +
                if (page.isBlank()) "" else "&pageToken=${enc(page)}"))
            val files = response.getJSONArray("files")
            for (i in 0 until files.length()) result.add(files.getJSONObject(i))
            page = response.optString("nextPageToken")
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
        return json(c).getString("id")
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
