package com.cashtracker.app

import android.content.Context
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import org.json.JSONObject
import org.json.JSONArray

object BackupRestore {
    fun restore(context: Context, input: InputStream,trustedLegacy:Boolean=false): Int = synchronized(CashDataLock.lock) {
        val stage = File.createTempFile("restore-", ".stage", context.cacheDir)
        check(stage.delete() && stage.mkdir())
        val installed = mutableListOf<File>()
        var previousDraft: ByteArray? = null
        var draftReplaced = false
        var committed=false
        try {
            val seen = mutableSetOf<String>()
            var total = 0L
            ZipInputStream(input).use { zip ->
                while(true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    require(!entry.isDirectory && seen.add(name) && seen.size <= 10000)
                    require(name in setOf("cashtracker-version.txt",CashVault.OWNER_ENTRY,"customers.json","active-draft.json",PermanentDeletion.FILE) ||
                        DailySalesStore.isPath(name) ||
                        name.matches(Regex("collections/[A-Za-z0-9-]{1,80}\\.json")) ||
                        name.matches(Regex("receipts/[A-Za-z0-9-]{1,80}/[A-Za-z0-9_.-]{1,180}")) ||
                        name.matches(Regex("invoice-photos/[A-Za-z0-9-]{1,80}/[a-f0-9]{64}\\.(jpg|png|webp)")))
                    val file = File(stage,name)
                    require(file.canonicalPath.startsWith(stage.canonicalPath + File.separator))
                    file.parentFile?.mkdirs()
                    file.outputStream().use { out ->
                        val buffer = ByteArray(32768)
                        var size = 0L
                        while(true) {
                            val n = zip.read(buffer)
                            if(n < 0) break
                            size += n; total += n
                            require(size <= 32L*1024*1024 && total <= 512L*1024*1024)
                            out.write(buffer,0,n)
                        }
                    }
                    zip.closeEntry()
                }
            }
            require(File(stage,"cashtracker-version.txt").readText() == "CashTracker backup schema 1")
            CashVault.verifyArchiveOwner(context,File(stage,CashVault.OWNER_ENTRY).takeIf{it.isFile}?.let{require(it.length()==64L);it.readText()},trustedLegacy)
            val originalFiles = stage.walkTopDown().filter { it.isFile && it.name !in setOf("cashtracker-version.txt",CashVault.OWNER_ENTRY) }.toList()
            originalFiles.forEach { file ->
                val name = file.relativeTo(stage).invariantSeparatorsPath
                when {
                    DailySalesStore.isPath(name) -> DailySalesStore.validateFile(name,file)
                    name == PermanentDeletion.FILE -> DeletedIds.parse(JSONObject(file.readText()))
                    name.startsWith("collections/") -> require(CollectionStore.decode(JSONObject(file.readText())).id + ".json" == file.name)
                    name == "active-draft.json" -> {
                        val j = JSONObject(file.readText())
                        CollectionStore.decode(j.getJSONObject("sheet"))
                        listOf("customer","invoice","amount","paid","method","reference").forEach { j.getString(it) }
                    }
                    name.startsWith("invoice-photos/") -> {
                        require(file.length() in 1..(25L*1024*1024))
                        val md=java.security.MessageDigest.getInstance("SHA-256")
                        file.inputStream().use{input->
                            val buffer=ByteArray(65536)
                            while(true){val n=input.read(buffer);if(n<0)break;md.update(buffer,0,n)}
                        }
                        val hash=md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
                        require(hash==file.nameWithoutExtension)
                        val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
                        android.graphics.BitmapFactory.decodeFile(file.path,bounds)
                        require(bounds.outWidth>0&&bounds.outHeight>0)
                    }
                    name == "customers.json" -> {
                        val a = JSONArray(file.readText())
                        for(i in 0 until a.length()) { val j = a.getJSONObject(i); j.getString("id"); j.getString("name"); j.getString("code") }
                    }
                }
            }
            RemittanceReceiptValidation.validate(stage,originalFiles.filter{it.relativeTo(stage).invariantSeparatorsPath.startsWith("collections/")}.map{CollectionStore.decode(JSONObject(it.readText()))})
            val localDeleted=PermanentDeletion.read(context.filesDir)
            val merged=localDeleted+PermanentDeletion.read(stage)
            PermanentDeletion.scrub(stage,merged)
            DailySalesStore.recoverFiles(context.filesDir)
            val files=stage.walkTopDown().filter{it.isFile&&it.name !in setOf("cashtracker-version.txt",CashVault.OWNER_ENTRY,PermanentDeletion.FILE)}.toList()
            files.forEach { file ->
                val name=file.relativeTo(stage).invariantSeparatorsPath
                val dest = File(context.filesDir,name)
                if (name == "active-draft.json" && dest.exists() && !dest.readBytes().contentEquals(file.readBytes())) {
                    val current = JSONObject(dest.readText())
                    val sheet = CollectionStore.decode(current.getJSONObject("sheet"))
                    require(sheet.invoices.isEmpty() && listOf("customer","invoice","amount","paid","reference").all { current.getString(it).isBlank() }) { "Current draft contains unsaved data" }
                    previousDraft = dest.readBytes()
                } else require(!dest.exists() || dest.readBytes().contentEquals(file.readBytes())) { "Existing data differs" }
                require(!File(dest.path+".bak").exists() && !File(dest.path+".new").exists())
            }
            files.forEach { file ->
                val dest = File(context.filesDir,file.relativeTo(stage).invariantSeparatorsPath)
                if (dest.name == "active-draft.json" && previousDraft != null) {
                    val atomic = android.util.AtomicFile(dest)
                    val stream = atomic.startWrite()
                    try { stream.write(file.readBytes()); atomic.finishWrite(stream); draftReplaced = true }
                    catch(e: Exception) { atomic.failWrite(stream); throw e }
                } else if(!dest.exists()) {
                    dest.parentFile?.mkdirs()
                    check(dest.createNewFile())
                    installed.add(dest)
                    file.inputStream().use { i -> dest.outputStream().use { i.copyTo(it) } }
                }
            }
            // Restore can never replace or roll back the deletion identities.
            PermanentDeletion.persist(context.filesDir,localDeleted+PermanentDeletion.read(stage))
            committed=true
            PermanentDeletion.scrub(context.filesDir)
            PermanentDeletion.scrubArchives(context.filesDir)
            runCatching{CashSyncPrefs.queue(context)}
            return@synchronized installed.size + if (draftReplaced) 1 else 0
        } catch(e: Exception) {
            if(committed)throw e
            installed.forEach { it.delete() }
            if (draftReplaced) {
                val atomic = android.util.AtomicFile(File(context.filesDir,"active-draft.json"))
                val stream = atomic.startWrite()
                try { stream.write(checkNotNull(previousDraft)); atomic.finishWrite(stream) }
                catch(rollback: Exception) { atomic.failWrite(stream); e.addSuppressed(rollback) }
            }
            throw e
        } finally { stage.deleteRecursively() }
    }
}
