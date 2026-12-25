package com.cashtracker.app
import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest

class ReceiptStore(private val context: Context) {
    private fun directory(paymentId: String): File {
        require(paymentId.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        return File(context.filesDir, "receipts/$paymentId").apply { mkdirs() }
    }
    fun list(paymentId: String): List<File> = directory(paymentId).listFiles().orEmpty().filter { it.isFile && !it.name.endsWith(".tmp") }.sortedBy { it.name }
    @Synchronized fun add(paymentId: String, uri: Uri): File {
        val type = context.contentResolver.getType(uri)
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
            val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            val target = File(dir,"$hash.$ext")
            if (!target.exists()) check(tmp.renameTo(target))
            return target
        } finally { tmp.delete() }
    }
}
