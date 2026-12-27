package com.cashtracker.app
import org.junit.Assert.*
import org.junit.Test
class InvoicePhotoMarkerTest {
    @Test fun markerIsBackwardsCompatibleAndMergesOnlyExactPhotoPaths(){
        val legacy=DeletedIds(invoices=setOf("old-invoice"))
        val path="invoice-photos/invoice-one/"+"a".repeat(64)+".jpg"
        val other="invoice-photos/invoice-two/"+"a".repeat(64)+".jpg"
        val combined=legacy+DeletedIds(invoicePhotoPaths=setOf(path))
        assertEquals(legacy,DeletedIds.parse(legacy.json()))
        assertEquals(combined,DeletedIds.parse(combined.json()))
        assertEquals(setOf(path),combined.invoicePhotoPaths)
        assertFalse(other in combined.invoicePhotoPaths)
        assertEquals(setOf("old-invoice"),combined.invoices)
        assertTrue(combined.payments.isEmpty())
        assertEquals(combined,combined+legacy)
    }
    @Test fun traversalAndInvalidFileNamesRejected(){
        for(p in listOf("../outside.jpg","invoice-photos/../"+"a".repeat(64)+".jpg","invoice-photos/id/not-a-hash.png","receipts/id/"+"a".repeat(64)+".jpg")){
            assertTrue(runCatching{DeletedIds(invoicePhotoPaths=setOf(p))}.isFailure)
        }
    }
}
