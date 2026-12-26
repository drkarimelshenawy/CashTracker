package com.cashtracker.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DailySalesQuantityUiTest {
    @get:Rule val compose=createComposeRule()
    @Test fun inlineIntegerAndHalf(){
        val product=DailySalesCatalog.companyTemplate().first()
        var value=0
        compose.setContent{
            var q by remember{mutableIntStateOf(0)}
            var open by remember{mutableStateOf(false)}
            MaterialTheme{
                SalesQuantityRow(SalesReportRow(product,q),open,{open=true},{open=false},{q=it;value=it;true})
            }
        }
        compose.onNodeWithTag("sales-number-1").assertExists()
        compose.onNodeWithTag("sales-quantity-"+product.id).performClick()
        compose.onNodeWithTag("sales-whole-"+product.id).performClick().performTextReplacement("2")
        compose.onNodeWithTag("sales-fraction-"+product.id+"-2").performClick()
        compose.onNodeWithTag("sales-quantity-"+product.id).assertTextContains("2 ½")
        compose.runOnIdle{assertEquals(10,value)}
    }
    @Test fun salesHomeCardMakesDailySalesReachable(){
        var opened=false
        compose.setContent{MaterialTheme{SalesHomeCard("3 من 86 صنفًا مباعًا اليوم",true,{opened=true})}}
        compose.onNodeWithText("المبيعات اليومية").assertExists()
        compose.onNodeWithText("3 من 86 صنفًا مباعًا اليوم").assertExists()
        compose.onNodeWithTag("home-sales-card").performClick()
        compose.runOnIdle{assertEquals(true,opened)}
    }
}
