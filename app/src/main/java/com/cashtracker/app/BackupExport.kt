package com.cashtracker.app

import android.content.Context
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object BackupExport {
    fun write(context: Context, output: OutputStream) = synchronized(CashDataLock.lock) {
        val root = context.filesDir
        DailySalesStore.recoverFiles(root)
        PermanentDeletion.scrub(root)
        RemittanceReceiptValidation.validate(root,File(root,"collections").listFiles().orEmpty().filter{it.isFile&&it.name.endsWith(".json")}.map{CollectionStore.decode(org.json.JSONObject(it.readText()))})
        val sources = listOf("collections","receipts","invoice-photos","customers.json","active-draft.json",PermanentDeletion.FILE,"sales")
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("cashtracker-version.txt"))
            zip.write("CashTracker backup schema 1".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            CashVault.ownerKey(context)?.let{owner->zip.putNextEntry(ZipEntry(CashVault.OWNER_ENTRY));zip.write(owner.toByteArray(Charsets.UTF_8));zip.closeEntry()}
            sources.forEach { name ->
                val source = File(root,name)
                if(source.exists()) source.walkTopDown().filter { it.isFile && listOf(".tmp", ".bak", ".new").none { suffix -> it.name.endsWith(suffix) } }.forEach { file ->
                    val relative=file.relativeTo(root).invariantSeparatorsPath
                    if(relative.startsWith("sales/"))DailySalesStore.validateFile(relative,file)
                    zip.putNextEntry(ZipEntry(relative))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }
}
