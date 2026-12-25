package com.cashtracker.app

import android.content.Context
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import org.json.JSONObject
import org.json.JSONArray

object BackupRestore {
    fun restore(context: Context, input: InputStream): Int {
        val stage = File.createTempFile("restore-", ".stage", context.cacheDir)
        check(stage.delete() && stage.mkdir())
        val installed = mutableListOf<File>()
        try {
            val seen = mutableSetOf<String>()
            var total = 0L
            ZipInputStream(input).use { zip ->
                while(true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    require(!entry.isDirectory && seen.add(name) && seen.size <= 10000)
                    require(name in setOf("cashtracker-version.txt","customers.json","active-draft.json") ||
                        name.matches(Regex("collections/[A-Za-z0-9-]{1,80}\\.json")) ||
                        name.matches(Regex("receipts/[A-Za-z0-9-]{1,80}/[A-Za-z0-9_.-]{1,180}")))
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
            val files = stage.walkTopDown().filter { it.isFile && it.name != "cashtracker-version.txt" }.toList()
            files.forEach { file ->
                val name = file.relativeTo(stage).invariantSeparatorsPath
                when {
                    name.startsWith("collections/") -> require(CollectionStore.decode(JSONObject(file.readText())).id + ".json" == file.name)
                    name == "active-draft.json" -> CollectionStore.decode(JSONObject(file.readText()).getJSONObject("sheet"))
                    name == "customers.json" -> {
                        val a = JSONArray(file.readText())
                        for(i in 0 until a.length()) { val j = a.getJSONObject(i); j.getString("id"); j.getString("name"); j.getString("code") }
                    }
                }
                val dest = File(context.filesDir,name)
                require(!dest.exists() || dest.readBytes().contentEquals(file.readBytes())) { "Existing data differs" }
                require(!File(dest.path+".bak").exists() && !File(dest.path+".new").exists())
            }
            files.forEach { file ->
                val dest = File(context.filesDir,file.relativeTo(stage).invariantSeparatorsPath)
                if(!dest.exists()) {
                    dest.parentFile?.mkdirs()
                    check(dest.createNewFile())
                    installed.add(dest)
                    file.inputStream().use { i -> dest.outputStream().use { i.copyTo(it) } }
                }
            }
            return installed.size
        } catch(e: Exception) {
            installed.forEach { it.delete() }
            throw e
        } finally { stage.deleteRecursively() }
    }
}
