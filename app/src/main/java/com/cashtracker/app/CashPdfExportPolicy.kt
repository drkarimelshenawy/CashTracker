package com.cashtracker.app

/** A visible PDF archive is separate from the restorable data backups. */
internal object CashPdfExportPolicy {
    const val FOLDER_NAME="CashTracker PDF"
    const val FOLDER_KIND="pdfFolderV1"
    const val FILE_KIND="collectionPdfV1"
    const val MIME="application/pdf"
    const val SYNC_KIND="collectionPdfSyncV1"
    private const val RENDER_VERSION="mediterraneo-form-v1"
    enum class ReportDecision { CREATE, UPDATE, UNCHANGED, CONFLICT }
    fun reportDecision(sourceHash:String,remote:List<Pair<String,Boolean>>):ReportDecision=when{
        remote.isEmpty()->ReportDecision.CREATE
        remote.size!=1||!remote[0].second->ReportDecision.CONFLICT
        remote[0].first==sourceHash->ReportDecision.UNCHANGED
        else->ReportDecision.UPDATE
    }
    fun validSheetId(id:String)=id.matches(Regex("[A-Za-z0-9-]{1,80}"))
    fun validHash(hash:String)=hash.matches(Regex("[a-f0-9]{64}"))
    fun contentHash(sheet:ByteArray,receiptPaths:List<String>,includeReceipts:Boolean):String{
        val digest=java.security.MessageDigest.getInstance("SHA-256")
        digest.update((RENDER_VERSION+"\u0000"+includeReceipts+"\u0000").toByteArray(Charsets.UTF_8))
        digest.update(sheet)
        if(includeReceipts)receiptPaths.sorted().forEach{digest.update(("\u0000"+it).toByteArray(Charsets.UTF_8))}
        return digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
    fun fileName(sheetNumber:String,date:String):String {
        val safe=sheetNumber.trim().filter{it.isLetterOrDigit()||it=='-'||it=='_'}.take(60).ifBlank{"unknown"}
        require(date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")))
        return "CashTracker-$safe-$date.pdf"
    }
}
