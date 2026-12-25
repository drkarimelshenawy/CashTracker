package com.cashtracker.app

import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** The original encrypted format stays byte-compatible; plain backups contain the same ZIP schema. */
object BackupEnvelope {
    const val MAX_BYTES = 540L * 1024 * 1024
    enum class Format(val extension: String, val driveKind: String) {
        PLAIN(".zip", "plainBackupV1"),
        ENCRYPTED(".ctbackup", "encryptedBackupV1")
    }

    fun format(file: File): Format = file.inputStream().use { input ->
        val prefix = ByteArray(8)
        var read = 0
        while (read < prefix.size) {
            val n = input.read(prefix, read, prefix.size - read)
            if (n < 0) break
            read += n
        }
        when {
            read == 8 && prefix.contentEquals("CTBACK01".toByteArray(Charsets.US_ASCII)) -> Format.ENCRYPTED
            read >= 4 && prefix[0] == 0x50.toByte() && prefix[1] == 0x4b.toByte() &&
                prefix[2] == 3.toByte() && prefix[3] == 4.toByte() -> Format.PLAIN
            else -> throw IllegalArgumentException("Unrecognized CashTracker backup")
        }
    }

    fun copyBounded(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(65536)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            require(total <= MAX_BYTES) { "Backup exceeds size limit" }
            output.write(buffer, 0, n)
        }
    }

    fun encode(zip: File, output: OutputStream, encrypt: Boolean, password: String) {
        require(format(zip) == Format.PLAIN && zip.length() <= MAX_BYTES)
        zip.inputStream().use { input ->
            if (encrypt) {
                require(password.length >= 8)
                BackupCrypto.encrypt(input, output, password)
            } else copyBounded(input, output)
        }
    }

    fun decode(source: File, output: OutputStream, password: String) {
        require(source.length() <= MAX_BYTES)
        val type = format(source)
        source.inputStream().use { input ->
            when (type) {
                Format.PLAIN -> copyBounded(input, output)
                Format.ENCRYPTED -> BackupCrypto.decrypt(input, output, password)
            }
        }
    }
}
