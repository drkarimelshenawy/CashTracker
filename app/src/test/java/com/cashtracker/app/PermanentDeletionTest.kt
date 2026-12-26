package com.cashtracker.app

import com.cashtracker.app.domain.*
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class PermanentDeletionTest {
    private val p=Payment("pay-a",BigDecimal("20"),PaymentMethod.CASH,"private-reference")
    private val q=Payment("pay-b",BigDecimal("15"),PaymentMethod.FAWRY)
    private val row=Invoice("invoice-a",Customer("customer-a","private-name"),"10",BigDecimal("100"),listOf(p,q))
    private val sheet=CollectionSheet("sheet-a","1","1","Agent",LocalDate.of(2026,12,26),listOf(row))
    @Test fun onePaymentUpdatesTotalsAndDoesNotTouchOtherPayments(){
        val markers=DeletedIds(payments=setOf(p.id),affectedSheets=setOf(sheet.id))
        val result=checkNotNull(markers.filter(sheet))
        assertEquals(listOf(q),result.invoices.single().payments)
        assertEquals(BigDecimal("15"),result.paid)
        assertEquals(BigDecimal("85"),result.remaining)
        assertEquals(BigDecimal("100"),result.total)
        assertEquals(result,markers.filter(result))
    }
    @Test fun entireSheetSuppressesEveryDescendant(){
        val markers=DeletedIds(sheets=setOf(sheet.id),affectedSheets=setOf(sheet.id)).descendants(sheet)
        assertNull(markers.filter(sheet))
        assertEquals(setOf(row.id),markers.invoices)
        assertEquals(setOf(p.id,q.id),markers.payments)
        val other=sheet.copy(id="sheet-b",invoices=emptyList())
        assertEquals(other,markers.filter(other))
        assertFalse(markers.json().toString().contains("private-reference"))
        assertFalse(markers.json().toString().contains("private-name"))
        assertEquals(markers,DeletedIds.parse(markers.json()))
    }
    @Test fun oldBackupCannotEraseDeletionMarkers(){
        val local=DeletedIds(payments=setOf(p.id),affectedSheets=setOf(sheet.id))
        assertEquals(local,local+DeletedIds())
        assertEquals(local,DeletedIds()+local)
        assertEquals(setOf(p.id,q.id),(local+DeletedIds(payments=setOf(q.id))).payments)
    }
    @Test(expected=IllegalArgumentException::class)
    fun unsafeAttachmentIdRejected(){DeletedIds(payments=setOf("../outside"))}
}
