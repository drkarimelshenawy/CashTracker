package com.cashtracker.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.cashtracker.app.domain.*
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CompactReportsUiTest {
    @get:Rule val compose=createComposeRule()

    private fun sheet(number:String,date:LocalDate,customer:String,paid:String,remitted:String):CollectionSheet{
        val invoice=Invoice(customer=Customer(name=customer),number=number,amount=BigDecimal("100"),
            payments=listOf(Payment(amount=BigDecimal(paid),method=PaymentMethod.CASH)))
        return CollectionSheet(number=number,agentCode="123",agentName="مندوب",date=date,
            invoices=listOf(invoice),remittances=listOf(CompanyRemittance(amount=BigDecimal(remitted))))
    }

    @Test fun summaryKeepsAllBalancesAndLabelsCoverageNotCollection(){
        val today=LocalDate.now()
        val sheets=listOf(sheet("11",today,"عميل أول","80","60"),sheet("12",today,"عميل ثاني","110","130"))
        val totals=remittanceTotals(sheets)
        assertEquals(BigDecimal("200"),totals.billed)
        assertEquals(BigDecimal("190"),totals.collected)
        assertEquals(BigDecimal("20"),totals.customerDue)
        assertEquals(BigDecimal("10"),totals.customerCredit)
        assertEquals(BigDecimal("190"),totals.remitted)
        assertEquals(BigDecimal("20"),totals.pending)
        assertEquals(BigDecimal("20"),totals.excess)
        compose.setContent{MaterialTheme{CashRemittanceSummary(sheets,true)}}
        listOf("ملخص عام","إجمالي الفواتير","إجمالي التحصيل","متبقي على العملاء","تم التوريد",
            "متبقي للتوريد","زيادة سداد العملاء","زيادة توريد تحتاج مراجعة","تغطية التحصيل بالتوريد 89%")
            .forEach{compose.onNodeWithText(it,substring=true).assertExists()}
    }

    @Test fun reportsPeriodTabsAndPendingActionsUseRealStoredSheets(){
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(app.cacheDir,"compact-report-test-"+UUID.randomUUID()).apply{mkdirs()}
        try{
            val store=CollectionStore(licensedStorageFixture(app,root))
            val today=LocalDate.now()
            val recent=sheet("71",today,"عميل اليوم","80","30")
            val old=sheet("72",today.minusDays(1),"عميل أمس","80","40")
            store.save(recent);store.save(old)
            var opened:String?=null
            var remitted:String?=null
            var history:String?=null
            compose.setContent{
                MaterialTheme{
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())){
                        CashReports(listOf(recent.id,old.id),store,onOpen={opened=it},onRemit={remitted=it.id},onHistory={history=it.id})
                    }
                }
            }
            compose.onNodeWithTag("report-period-row").assertExists()
            compose.onNodeWithTag("report-period-1").performClick()
            compose.onNodeWithText("عميل اليوم").assertExists()
            compose.onNodeWithText("عميل أمس").assertDoesNotExist()
            compose.onNode(hasClickAction() and hasText("عميل اليوم")).performScrollTo().performClick()
            compose.runOnIdle{assertEquals(recent.id,opened)}
            compose.onNode(hasClickAction() and hasText("متبقي للتوريد")).performScrollTo().performClick()
            compose.onNodeWithText("كشف 71",substring=true).assertExists()
            compose.onNodeWithText("كشف 72",substring=true).assertDoesNotExist()
            compose.onNodeWithText("توريد الكشف").performScrollTo().performClick()
            compose.runOnIdle{assertEquals(recent.id,remitted)}
            compose.onNodeWithText("سجل الوصولات").performScrollTo().performClick()
            compose.runOnIdle{assertEquals(recent.id,history)}
            compose.onNodeWithTag("report-period-2").performScrollTo().performClick()
            compose.onNodeWithText("كشف 72",substring=true).assertExists()
            compose.onNodeWithText("كشف 71",substring=true).assertDoesNotExist()
        }finally{root.deleteRecursively()}
    }
}
