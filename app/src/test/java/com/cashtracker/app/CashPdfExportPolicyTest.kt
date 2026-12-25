package com.cashtracker.app

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import org.junit.Assert.*
import org.junit.Test

class CashPdfExportPolicyTest {
    @Test fun fileNamesIncludeSheetAndDateWithoutPathTraversal(){
        assertEquals("CashTracker-٣-2026-12-25.pdf",CashPdfExportPolicy.fileName("٣","2026-12-25"))
        assertEquals("CashTracker-123-2026-12-25.pdf",CashPdfExportPolicy.fileName("../123/","2026-12-25"))
        assertThrows(IllegalArgumentException::class.java){CashPdfExportPolicy.fileName("1","../bad")}
    }
    private class FakeConnection(url:URL,val reply:String):HttpURLConnection(url){
        val posted=ByteArrayOutputStream()
        override fun connect(){}
        override fun disconnect(){}
        override fun usingProxy()=false
        override fun getResponseCode()=200
        override fun getInputStream()=ByteArrayInputStream(reply.toByteArray())
        override fun getOutputStream()=posted
    }
    @Test fun uploadsReadablePdfIntoSeparateFolder(){
        val requests=mutableListOf<FakeConnection>()
        val replies=listOf("{\"files\":[]}","{\"id\":\"pdf_folder\"}","{\"id\":\"pdf_file\"}")
        val store=DriveBackupStore("test-token"){url->FakeConnection(url,replies[requests.size]).also{requests+=it}}
        val file=File.createTempFile("cash-pdf-test",".pdf")
        try{
            file.writeText("%PDF-1.4\nfixture\n%%EOF")
            assertEquals("pdf_file",store.uploadPdf(file,"CashTracker-1-2026-12-25.pdf"))
            val query=URLDecoder.decode(requests[0].url.query,"UTF-8")
            assertTrue(query.contains(CashPdfExportPolicy.FOLDER_KIND))
            assertFalse(query.contains("backupFolderV1"))
            val folder=requests[1].posted.toString("UTF-8")
            assertTrue(folder.contains(CashPdfExportPolicy.FOLDER_NAME))
            val payload=requests[2].posted.toString("UTF-8")
            assertTrue(payload.contains("pdf_folder"))
            assertTrue(payload.contains("application/pdf"))
            assertTrue(payload.contains("collectionPdfV1"))
            assertTrue(payload.contains("%PDF-1.4\nfixture\n%%EOF"))
            assertFalse(payload.contains("encryptedBackupV1"))
            assertEquals("POST",requests[2].requestMethod)
        }finally{file.delete()}
    }
    @Test fun rejectsNonPdfBeforeAnyNetworkCall(){
        val store=DriveBackupStore("test-token"){error("must not connect")}
        val file=File.createTempFile("cash-bad-test",".pdf")
        try{
            file.writeText("not a document")
            assertThrows(IllegalArgumentException::class.java){store.uploadPdf(file,"bad.pdf")}
            file.writeText("%PDF-1.4")
            assertThrows(IllegalArgumentException::class.java){store.uploadPdf(file,"../bad.pdf")}
        }finally{file.delete()}
    }
    @Test fun sourceHashTracksEditsAndOnlyOptedInReceipts(){
        val data="saved sheet".toByteArray()
        val a=CashPdfExportPolicy.contentHash(data,listOf("a"),false)
        assertEquals(a,CashPdfExportPolicy.contentHash(data,listOf("b"),false))
        assertNotEquals(a,CashPdfExportPolicy.contentHash("edited sheet".toByteArray(),listOf("a"),false))
        assertNotEquals(a,CashPdfExportPolicy.contentHash(data,listOf("a"),true))
        assertEquals(CashPdfExportPolicy.contentHash(data,listOf("a","b"),true),CashPdfExportPolicy.contentHash(data,listOf("b","a"),true))
    }
    @Test fun automaticCreateAndUpdateReuseStableDriveFileId(){
        val file=File.createTempFile("cash-sync-pdf-test",".pdf")
        try{
            file.writeText("%PDF-1.4\nfixture")
            val md5=java.security.MessageDigest.getInstance("MD5").digest(file.readBytes()).joinToString(""){"%02x".format(it.toInt() and 255)}
            val replies=listOf("{\"ids\":[\"stable_id\"]}","{\"id\":\"stable_id\",\"md5Checksum\":\"$md5\"}","{\"id\":\"stable_id\",\"md5Checksum\":\"$md5\"}")
            val requests=mutableListOf<FakeConnection>()
            val drive=DriveBackupStore("test"){url->FakeConnection(url,replies[requests.size]).also{requests+=it}}
            val id=drive.generatePdfId()
            val first=drive.putSyncedPdf(file,"CashTracker-1-2026-12-25.pdf","folder","sheet-uuid","a".repeat(64),id,false)
            assertEquals(id,first.id)
            val updated=drive.putSyncedPdf(file,"CashTracker-1-2026-12-25.pdf","folder","sheet-uuid","b".repeat(64),first.id,true)
            assertEquals(first.id,updated.id)
            val created=requests[1].posted.toString("UTF-8")
            val changed=requests[2].posted.toString("UTF-8")
            assertTrue(created.contains("stable_id"));assertTrue(created.contains("parents"))
            assertTrue(changed.contains(CashPdfExportPolicy.SYNC_KIND));assertTrue(changed.contains("sheet-uuid"))
            assertFalse(changed.contains("parents"))
            assertTrue(requests[2].url.path.endsWith("/stable_id"))
            assertEquals("PATCH",requests[2].getRequestProperty("X-HTTP-Method-Override"))
            assertEquals(md5,updated.actualMd5)
        }finally{file.delete()}
    }
    @Test fun revokedAutoConsentStopsBeforeConnecting(){
        val store=DriveBackupStore("test",checkActive={error("consent disabled")}){error("must not connect")}
        assertThrows(IllegalStateException::class.java){store.generatePdfId()}
    }
    @Test fun unchangedPdfIsSkippedAndConflictsNeverOverwrite(){
        val hash="a".repeat(64)
        val other="b".repeat(64)
        assertEquals(CashPdfExportPolicy.ReportDecision.CREATE,CashPdfExportPolicy.reportDecision(hash,emptyList()))
        assertEquals(CashPdfExportPolicy.ReportDecision.UNCHANGED,CashPdfExportPolicy.reportDecision(hash,listOf(hash to true)))
        assertEquals(CashPdfExportPolicy.ReportDecision.UPDATE,CashPdfExportPolicy.reportDecision(hash,listOf(other to true)))
        assertEquals(CashPdfExportPolicy.ReportDecision.CONFLICT,CashPdfExportPolicy.reportDecision(hash,listOf(hash to false)))
        assertEquals(CashPdfExportPolicy.ReportDecision.CONFLICT,CashPdfExportPolicy.reportDecision(hash,listOf(hash to true,other to true)))
    }
    @Test fun managedLookupDoesNotSelectManualPdfOrBackup(){
        val requests=mutableListOf<FakeConnection>()
        val drive=DriveBackupStore("test"){url->FakeConnection(url,"{\"files\":[]}").also{requests+=it}}
        assertTrue(drive.syncedPdfs("pdf_folder").isEmpty())
        val query=URLDecoder.decode(requests.single().url.query,"UTF-8")
        assertTrue(query.contains("collectionPdfSyncV1"))
        assertFalse(query.contains("collectionPdfV1"))
        assertFalse(query.contains("backupFolderV1"))
        assertFalse(query.contains("in parents"))
    }
}
