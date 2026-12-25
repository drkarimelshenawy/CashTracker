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
}
