package com.cashtracker.app

/** A visible PDF archive is separate from the restorable data backups. */
internal object CashPdfExportPolicy {
    const val FOLDER_NAME="CashTracker PDF"
    const val FOLDER_KIND="pdfFolderV1"
    const val FILE_KIND="collectionPdfV1"
    const val MIME="application/pdf"
    fun fileName(sheetNumber:String,date:String):String {
        val safe=sheetNumber.trim().filter{it.isLetterOrDigit()||it=='-'||it=='_'}.take(60).ifBlank{"unknown"}
        require(date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")))
        return "CashTracker-$safe-$date.pdf"
    }
}
