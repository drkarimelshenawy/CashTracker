package com.cashtracker.app

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupEnvelopeTest {
    private fun fixture() = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("cashtracker-version.txt"))
            zip.write("CashTracker backup schema 1".toByteArray())
            zip.closeEntry()
        }
    }.toByteArray()

    @Test fun plainBackupRoundTripsWithoutPassword() {
        val dir=Files.createTempDirectory("ct-plain").toFile()
        try {
            val original=dir.resolve("original.zip").apply { writeBytes(fixture()) }
            val copy=dir.resolve("backup.zip")
            copy.outputStream().use { BackupEnvelope.encode(original,it,false,"") }
            assertEquals(BackupEnvelope.Format.PLAIN,BackupEnvelope.format(copy))
            val output=ByteArrayOutputStream()
            BackupEnvelope.decode(copy,output,"")
            assertArrayEquals(original.readBytes(),output.toByteArray())
        } finally { dir.deleteRecursively() }
    }

    @Test fun encryptedAndLegacyBackupsUseSameFormat() {
        val dir=Files.createTempDirectory("ct-encrypted").toFile()
        try {
            val original=dir.resolve("original.zip").apply { writeBytes(fixture()) }
            val current=dir.resolve("current.ctbackup")
            val legacy=dir.resolve("legacy.ctbackup")
            current.outputStream().use { BackupEnvelope.encode(original,it,true,"password123") }
            legacy.outputStream().use { out -> original.inputStream().use { BackupCrypto.encrypt(it,out,"password123") } }
            for(file in listOf(current,legacy)) {
                assertEquals(BackupEnvelope.Format.ENCRYPTED,BackupEnvelope.format(file))
                val out=ByteArrayOutputStream()
                BackupEnvelope.decode(file,out,"password123")
                assertArrayEquals(original.readBytes(),out.toByteArray())
                assertTrue(runCatching { BackupEnvelope.decode(file,ByteArrayOutputStream(),"wrong123") }.isFailure)
                assertTrue(runCatching { BackupEnvelope.decode(file,ByteArrayOutputStream(),"") }.isFailure)
            }
            assertFalse(current.readBytes().contentEquals(legacy.readBytes()))
        } finally { dir.deleteRecursively() }
    }

    @Test fun rejectsUnknownFileAndShortEncryptionPassword() {
        val dir=Files.createTempDirectory("ct-invalid").toFile()
        try {
            val bad=dir.resolve("fake.zip").apply{writeText("not a backup")}
            assertTrue(runCatching { BackupEnvelope.format(bad) }.isFailure)
            val original=dir.resolve("original.zip").apply{writeBytes(fixture())}
            assertTrue(runCatching { BackupEnvelope.encode(original,ByteArrayOutputStream(),true,"short") }.isFailure)
            val copied=ByteArrayOutputStream()
            BackupEnvelope.copyBounded(ByteArrayInputStream(original.readBytes()),copied)
            assertArrayEquals(original.readBytes(),copied.toByteArray())
        } finally { dir.deleteRecursively() }
    }
}
