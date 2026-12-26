package com.cashtracker.app

import com.cashtracker.app.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import org.json.JSONObject

class CompanyRemittanceTest {
    private val day=LocalDate.of(2026,12,26)
    private fun bd(n:String)=BigDecimal(n)
    private fun sheet(id:String="sheet-1",paid:String="6000",billed:String="10000")=CollectionSheet(
        id=id,number=id,agentCode="1",agentName="مندوب",date=day,
        invoices=listOf(Invoice(id="invoice-"+id,customer=Customer(name="عميل"),number="1",amount=bd(billed),payments=listOf(Payment(id="payment-"+id,amount=bd(paid),method=PaymentMethod.CASH)))))
    @Test fun partialThenFullAndDeleteLeaveCustomerLedgerUnchanged(){
        val base=sheet()
        val first=CompanyRemittance("remit-1",bd("4000"),day)
        val second=CompanyRemittance("remit-2",bd("2000"),day)
        val partial=base.addRemittance(first)
        assertEquals(RemittanceStatus.PARTIAL,partial.remittanceStatus)
        assertEquals(bd("2000"),partial.pendingRemittance)
        val full=partial.addRemittance(second)
        assertEquals(RemittanceStatus.COMPLETE,full.remittanceStatus)
        assertEquals(bd("6000"),full.remitted)
        val deleted=DeletedIds(payments=setOf(second.id)).filter(full)!!
        assertEquals(base.invoices,deleted.invoices)
        assertEquals(base.paid,deleted.paid)
        assertEquals(bd("2000"),deleted.pendingRemittance)
    }
    @Test fun cannotOverRemitOrUseZeroOrFractionalPiasters(){
        val base=sheet()
        assertTrue(runCatching{base.addRemittance(CompanyRemittance(amount=bd("6000.01")))}.isFailure)
        assertTrue(runCatching{CompanyRemittance(amount=bd("0"))}.isFailure)
        assertTrue(runCatching{CompanyRemittance(amount=bd("0.001"))}.isFailure)
        assertEquals(bd("12.34"),parseRemittanceAmount("١٢٫٣٤"))
        assertNull(parseRemittanceAmount("1e2"))
    }
    @Test fun changedCollectionDoesNotEraseCompanyReceiptAndShowsExcess(){
        val full=sheet().addRemittance(CompanyRemittance("remit-1",bd("6000"),day))
        val edited=full.copy(invoices=full.invoices.map{it.copy(payments=emptyList())})
        assertEquals(RemittanceStatus.EXCESS,edited.remittanceStatus)
        assertEquals(bd("6000"),edited.excessRemittance)
        assertEquals(full.remittances,edited.remittances)
    }
    @Test fun exactSerializationAndLegacyCompatibility(){
        val original=sheet()
        val old=CollectionStore.encode(original)
        assertFalse(old.has("remittances"))
        assertEquals(original,CollectionStore.decode(JSONObject(old.toString())))
        val new=original.addRemittance(CompanyRemittance("remit-1",bd("4567.89"),day))
        assertEquals(new,CollectionStore.decode(JSONObject(CollectionStore.encode(new).toString())))
    }
    @Test fun sheetDeletionMarksCompanyReceiptOwner(){
        val s=sheet().addRemittance(CompanyRemittance("remit-1",bd("500"),day))
        val marker=DeletedIds(sheets=setOf(s.id)).descendants(s)
        assertTrue("remit-1" in marker.payments)
        assertNull(marker.filter(s))
    }
    @Test fun remainingBalancesAreNotOffsetByOtherCustomersOrSheets(){
        val a=sheet("a",paid="6000",billed="10000")
        val b=sheet("b",paid="10000",billed="9000").addRemittance(CompanyRemittance("remit-b",bd("10000"),day))
        val edited=b.copy(invoices=b.invoices.map{it.copy(payments=listOf(Payment(amount=bd("9000"),method=PaymentMethod.CASH)))})
        val totals=remittanceTotals(listOf(a,edited))
        assertEquals(bd("4000"),totals.customerDue)
        assertEquals(bd("6000"),totals.pending)
        assertEquals(bd("1000"),totals.excess)
    }
}
