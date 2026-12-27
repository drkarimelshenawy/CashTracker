package com.cashtracker.app
import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest

class ReceiptStore(private val context: Context, private val invoicePhotos:Boolean = false, private val staged:Boolean = false, private val remittancePhoto:Boolean = false) {
    init { require(!staged || invoicePhotos); require(!remittancePhoto || (!invoicePhotos && !staged)) }
    private fun directory(paymentId: String): File {
        require(paymentId.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        return File(context.filesDir, (if(staged)"pending-invoice-photos" else if(invoicePhotos)"invoice-photos" else "receipts")+"/$paymentId").apply { mkdirs() }
    }
    private fun path(ownerId:String,file:File)="invoice-photos/$ownerId/${file.name}"
    fun list(paymentId: String): List<File> = synchronized(CashDataLock.lock) {
        val deleted=PermanentDeletion.read(context.filesDir)
        if(paymentId in (if(staged)deleted.sheets else if(invoicePhotos)deleted.invoices else deleted.payments))emptyList()
        else directory(paymentId).listFiles().orEmpty().filter { it.isFile && !it.name.endsWith(".tmp") && (staged||!invoicePhotos||path(paymentId,it) !in deleted.invoicePhotoPaths) }.sortedBy { it.name }
    }
    @Synchronized fun add(paymentId: String, uri: Uri): File = synchronized(CashDataLock.lock) {
        CashVault.checkActive(context)
        val deleted=PermanentDeletion.read(context.filesDir)
        require(paymentId !in (if(staged)deleted.sheets else if(invoicePhotos)deleted.invoices else deleted.payments))
        val type = context.contentResolver.getType(uri)
        if(invoicePhotos||remittancePhoto)require(type in setOf("image/jpeg","image/png","image/webp"))
        val ext = when(type) { "image/jpeg" -> "jpg"; "image/png" -> "png"; "application/pdf" -> "pdf"; "image/webp" -> "webp"; else -> error("Unsupported receipt format") }
        val dir = directory(paymentId)
        val tmp = File.createTempFile("receipt-", ".tmp", dir)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                tmp.outputStream().use { out ->
                    val buffer = ByteArray(65536); var total = 0L
                    while(true) {
                        val n = input.read(buffer); if(n < 0) break
                        total += n; require(total <= 25L*1024*1024)
                        digest.update(buffer,0,n); out.write(buffer,0,n)
                    }
                    require(total > 0); out.fd.sync()
                }
            }
            if(invoicePhotos||remittancePhoto){
                val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
                android.graphics.BitmapFactory.decodeFile(tmp.path,bounds)
                require(bounds.outWidth>0&&bounds.outHeight>0&&bounds.outMimeType in setOf("image/jpeg","image/png","image/webp"))
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            val target = File(dir,"$hash.$ext")
            if(invoicePhotos&&!staged)require(path(paymentId,target) !in deleted.invoicePhotoPaths){"Previously removed image"}
            CashVault.checkActive(context)
            if (!target.exists()) check(tmp.renameTo(target))
            if(!staged)runCatching{CashSyncPrefs.queue(context)}
            return@synchronized target
        } finally { tmp.delete() }
    }
    private fun requireOwned(ownerId:String,file:File) {
        val dir=directory(ownerId).canonicalFile
        require(file.canonicalFile.parentFile==dir && file in list(ownerId))
    }
    @Synchronized fun stageForEditing(ownerId:String,file:File):File=synchronized(CashDataLock.lock){
        CashVault.checkActive(context);require(invoicePhotos);requireOwned(ownerId,file)
        InvoicePhotoIO.stageExisting(context,file)
    }
    private fun eraseOwned(ownerId:String,file:File) {
        if(invoicePhotos&&!staged){
            val root=context.filesDir
            val marker=PermanentDeletion.read(root)+DeletedIds(invoicePhotoPaths=setOf(path(ownerId,file)))
            PermanentDeletion.persist(root,marker)
            // The committed identity hides this image even if cleanup is interrupted.
            // Existing startup/export recovery scrubs the file and old local archives.
            runCatching{PermanentDeletion.scrub(root,marker)}
            runCatching{PermanentDeletion.scrubArchives(root)}
        }else check(file.delete())
        if(!staged)runCatching{CashSyncPrefs.queue(context)}
    }
    @Synchronized fun remove(ownerId:String,file:File)=synchronized(CashDataLock.lock){
        CashVault.checkActive(context);requireOwned(ownerId,file)
        if(invoicePhotos&&!staged)CashSyncArchive.recover(context)
        requireOwned(ownerId,file);eraseOwned(ownerId,file)
    }
    /** Validate/store the replacement before retiring the original. Same-content edit is a no-op. */
    @Synchronized fun replace(ownerId:String,old:File,uri:Uri):File=synchronized(CashDataLock.lock){
        CashVault.checkActive(context);require(invoicePhotos)
        if(!staged)CashSyncArchive.recover(context)
        requireOwned(ownerId,old)
        val before=list(ownerId).toSet()
        val replacement=add(ownerId,uri)
        if(replacement==old)return@synchronized old
        try{
            CashVault.checkActive(context);requireOwned(ownerId,old)
            eraseOwned(ownerId,old)
        }catch(e:Exception){
            if(replacement !in before)replacement.delete()
            throw e
        }
        replacement
    }
    /** Move only this draft's verified images to the new invoice ID; never save a collection early. */
    @Synchronized fun promote(ownerId:String,invoiceId:String):Boolean=synchronized(CashDataLock.lock){
        CashVault.checkActive(context)
        require(staged&&invoicePhotos&&invoiceId.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        val source=directory(ownerId)
        if(list(ownerId).isEmpty())return@synchronized false
        val parent=File(context.filesDir,"invoice-photos").apply{mkdirs()}
        val target=File(parent,invoiceId)
        require(!target.exists() || (target.isDirectory&&target.listFiles().orEmpty().isEmpty()&&target.delete()))
        check(source.renameTo(target))
        true
    }
    @Synchronized fun undoPromote(ownerId:String,invoiceId:String)=synchronized(CashDataLock.lock){
        CashVault.checkActive(context)
        require(staged&&invoicePhotos&&invoiceId.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        val source=File(context.filesDir,"invoice-photos/$invoiceId")
        if(source.exists()){
            val target=directory(ownerId)
            require(target.listFiles().orEmpty().isEmpty()&&target.delete())
            check(source.renameTo(target))
        }
    }
}
