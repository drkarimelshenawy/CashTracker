package com.cashtracker.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.cashtracker.app.domain.CollectionSheet
import com.cashtracker.app.domain.CompanyRemittance
import com.cashtracker.app.domain.Customer
import com.cashtracker.app.domain.Invoice
import com.cashtracker.app.domain.Payment
import com.cashtracker.app.domain.PaymentMethod
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CompactCollectionCardsUiTest {
    @get:Rule val compose=createComposeRule()

    private fun sheet(number:String,remitted:String):CollectionSheet{
        fun payment(amount:String)=Payment(amount=BigDecimal(amount),method=PaymentMethod.CASH)
        val invoices=listOf(
            Invoice(customer=Customer(name="عميل أول"),number="1",amount=BigDecimal("1000"),payments=listOf(payment("200"))),
            Invoice(customer=Customer(name="عميل ثاني"),number="2",amount=BigDecimal("100"),payments=listOf(payment("200")))
        )
        return CollectionSheet(number=number,agentCode="123",agentName="مندوب",date=LocalDate.of(2026,12,27),
            invoices=invoices,remittances=listOf(CompanyRemittance(amount=BigDecimal(remitted))))
    }

    @Test fun homePagerShowsCompleteBalanceThenOtherSheetWithRemitAction(){
        val complete=sheet("17","400")
        val partial=sheet("18","150")
        var clicked:String?=null
        compose.setContent{
            MaterialTheme{
                CashCurrentCollectionPager(complete,listOf(partial)){clicked=it.number}
            }
        }
        compose.onNodeWithText("فاتورة التحصيل الحالية · 17").assertIsDisplayed()
        compose.onNodeWithText("2 فاتورة").assertIsDisplayed()
        compose.onNodeWithText("إجمالي التحصيل").assertIsDisplayed()
        compose.onNodeWithText(cashMoney(BigDecimal("1100"))).assertIsDisplayed()
        compose.onNodeWithText(cashMoney(BigDecimal("800"))).assertIsDisplayed()
        compose.onNodeWithText("زيادة سداد العملاء").assertIsDisplayed()
        compose.onNodeWithText(cashMoney(BigDecimal("100"))).assertIsDisplayed()
        compose.onNodeWithText("✓ تم التوريد بالكامل").assertIsDisplayed()
        compose.onNodeWithText("اسحب للتنقل بين الكشوف",substring=true).assertIsDisplayed()
        compose.onNodeWithTag("home-collection-pager").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("فاتورة التحصيل الحالية · 18").assertIsDisplayed()
        compose.onNodeWithText("● توريد جزئي").assertIsDisplayed()
        compose.onNodeWithText(cashMoney(BigDecimal("250"))).assertIsDisplayed()
        compose.onNodeWithText("توريد الفاتورة").performClick()
        compose.runOnIdle { assertEquals("18",clicked) }
    }

    @Test fun compactSavedSheetPreservesOpeningAndAllActions(){
        val partial=sheet("44","150")
        var action=""
        compose.setContent{
            MaterialTheme{
                CashSavedSheetCard(partial,print={action="print"},delete={action="delete"},
                    remit={action="remit"},history={action="history"},open={action="open"})
            }
        }
        fun text(label:String)=compose.onNodeWithText(label,useUnmergedTree=true)
        text("كشف 44").assertIsDisplayed()
        text("2 فاتورة").assertIsDisplayed()
        text("● توريد جزئي").assertIsDisplayed()
        text(cashMoney(BigDecimal("1100"))).assertIsDisplayed()
        text(cashMoney(BigDecimal("800"))).assertIsDisplayed()
        text(cashMoney(BigDecimal("250"))).assertIsDisplayed()
        compose.onNodeWithText("توريد الكشف").performClick()
        compose.runOnIdle{assertEquals("remit",action)}
        compose.onNodeWithText("الوصولات").performClick()
        compose.runOnIdle{assertEquals("history",action)}
        compose.onNodeWithText("طباعة / PDF").performClick()
        compose.runOnIdle{assertEquals("print",action)}
        compose.onNodeWithText("حذف الكشف").performClick()
        compose.runOnIdle{assertEquals("delete",action)}
        compose.onNode(hasClickAction() and hasText("كشف 44")).performClick()
        compose.runOnIdle{assertEquals("open",action)}
    }

    @Test fun completedHomePagerHasNoRedundantRemitButton(){
        val complete=sheet("55","400")
        compose.setContent{MaterialTheme{CashCurrentCollectionPager(complete,emptyList()) {}}}
        compose.onNodeWithText("✓ تم التوريد بالكامل").assertIsDisplayed()
        compose.onNodeWithText("توريد الفاتورة").assertDoesNotExist()
    }

    @Test fun completedSavedSheetHasNoRedundantRemitButton(){
        val complete=sheet("55","400")
        compose.setContent{
            MaterialTheme{
                CashSavedSheetCard(complete,remit={},history={},open={})
            }
        }
        compose.onNodeWithText("✓ تم التوريد بالكامل",useUnmergedTree=true).assertIsDisplayed()
        compose.onNodeWithText("توريد الكشف",useUnmergedTree=true).assertDoesNotExist()
        compose.onNodeWithText("الوصولات",useUnmergedTree=true).assertIsDisplayed()
    }
}
