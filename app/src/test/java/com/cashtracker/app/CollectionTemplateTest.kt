package com.cashtracker.app

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
class CollectionTemplateTest {
    @Test fun fixedA4RowsAndColumns(){
        assertEquals(20,MediterraneoTemplate.ROWS)
        assertEquals(7,MediterraneoTemplate.columns().size)
        assertTrue(MediterraneoTemplate.columns().asList().zipWithNext().all{(a,b)->a<b})
        assertEquals(251.4f,MediterraneoTemplate.BOTTOM,.03f)
        assertEquals(25.5f+MediterraneoTemplate.CONTENT_SHIFT_Y,297f-(283.2f+MediterraneoTemplate.CONTENT_SHIFT_Y),.01f)
    }
    @Test fun numericInvoiceIdsPreserveLeadingZeros(){
        assertEquals("001234",invoiceDigits("00١٢۳۴"))
        assertEquals("12",invoiceDigits("a1-٢"))
        assertFalse(isInvoiceDigits("A12"))
        assertFalse(isInvoiceDigits(""))
        assertTrue(isInvoiceDigits("٠٠١۲"))
    }
    @Test fun paymentStatusIsDerivedFromActualMoney(){
        assertEquals("باقي 250.5",paymentStatusText(BigDecimal("1500.50"),BigDecimal("1250")))
        assertEquals("خالص",paymentStatusText(BigDecimal("2500.00"),BigDecimal("2500")))
        assertEquals("زيادة سداد 5",paymentStatusText(BigDecimal("10"),BigDecimal("15")))
        assertEquals("باقي 250 - ملاحظة",printedInvoiceNotes("ملاحظة",BigDecimal("1500"),BigDecimal("1250")))
        assertEquals("خالص",printedInvoiceNotes("خالص",BigDecimal("1250"),BigDecimal("1250")))
    }
}
