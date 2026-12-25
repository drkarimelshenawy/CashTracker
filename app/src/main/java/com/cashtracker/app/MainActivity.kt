package com.cashtracker.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.cashtracker.app.domain.*
import java.math.BigDecimal
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF008A55), secondary = Color(0xFF082C50))) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { CollectionEditor() }
            }
        }
    }
}

@Composable
private fun CollectionEditor() {
    var agent by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var customer by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var paid by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val invoices = remember { mutableStateListOf<Invoice>() }
    val sheet = CollectionSheet(number = "", agentCode = code, agentName = agent, date = LocalDate.now(), invoices = invoices.toList())
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("CashTracker", style = MaterialTheme.typography.headlineMedium)
        Text("كشف تحصيل جديد")
        OutlinedTextField(agent, { agent = it }, label = { Text("اسم المندوب") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(code, { code = it }, label = { Text("كود المندوب") }, modifier = Modifier.fillMaxWidth())
        Text(sheet.date.toString())
        HorizontalDivider()
        OutlinedTextField(customer, { customer = it }, label = { Text("اسم العميل") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(number, { number = it }, label = { Text("رقم الفاتورة") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(amount, { amount = it }, label = { Text("قيمة الفاتورة") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(paid, { paid = it }, label = { Text("السداد") }, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            runCatching {
                val value = amount.toBigDecimal()
                val payment = if (paid.isBlank()) BigDecimal.ZERO else paid.toBigDecimal()
                require(payment.signum() >= 0)
                val invoice = Invoice(customer = Customer(name = customer.trim()), number = number.trim(), amount = value,
                    payments = if (payment.signum() == 0) emptyList() else listOf(Payment(amount = payment, method = PaymentMethod.CASH)))
                require(invoices.none { it.customer.name == invoice.customer.name && it.number == invoice.number })
                invoices.add(invoice)
            }.onSuccess { customer = ""; number = ""; amount = ""; paid = ""; error = "" }
                .onFailure { error = "راجع البيانات وتأكد من عدم تكرار الفاتورة" }
        }, modifier = Modifier.fillMaxWidth()) { Text("إضافة فاتورة") }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        invoices.forEach { invoice ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(invoice.customer.name + " — " + invoice.number)
                    Text("القيمة: " + invoice.amount.toPlainString() + " | السداد: " + invoice.paid.toPlainString())
                    Text(invoice.statusArabic)
                    TextButton(onClick = { invoices.remove(invoice) }) { Text("حذف") }
                }
            }
        }
        HorizontalDivider()
        Text("إجمالي الفواتير: " + sheet.total.toPlainString())
        Text("إجمالي السداد: " + sheet.paid.toPlainString())
        Text("المتبقي: " + sheet.remaining.toPlainString())
        Text("نسخة تطوير أولية — البيانات مؤقتة وغير محفوظة")
    }
}
