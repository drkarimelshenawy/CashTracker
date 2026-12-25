package com.cashtracker.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cashtracker.app.domain.PaymentMethod
import java.math.BigDecimal
import java.time.LocalDate

@Composable
internal fun CashReports(savedIds: List<String>, store: CollectionStore) {
    val reads = remember(savedIds) { savedIds.map { runCatching { store.read(it) } } }
    val today = LocalDate.now()
    var period by remember { mutableIntStateOf(0) }
    var from by remember { mutableStateOf(today.withDayOfMonth(1)) }
    var to by remember { mutableStateOf(today) }
    val labels = listOf("الكل", "اليوم", "أمس", "الشهر", "فترة مخصصة")
    val range = when (period) {
        1 -> today to today
        2 -> today.minusDays(1) to today.minusDays(1)
        3 -> today.withDayOfMonth(1) to today.withDayOfMonth(today.lengthOfMonth())
        4 -> from to to
        else -> null
    }
    val selected = reads.mapNotNull { it.getOrNull() }.filter { s ->
        range == null || (!s.date.isBefore(range.first) && !s.date.isAfter(range.second))
    }.sortedByDescending { it.date }
    val rows = selected.flatMap { it.invoices }
    val total = rows.fold(BigDecimal.ZERO) { sum, row -> sum + row.amount }
    val paid = rows.fold(BigDecimal.ZERO) { sum, row -> sum + row.paid }
    PageHeading("التقارير", "ملخص الكشوف المحفوظة")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, label -> FilterChip(selected = i == period, onClick = { period = i }, label = { Text(label) }) }
    }
    if (period == 4) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateField("من", from.toString(), { from = LocalDate.parse(it) }, true, Modifier.weight(1f))
            DateField("إلى", to.toString(), { to = LocalDate.parse(it) }, true, Modifier.weight(1f))
        }
        if (from.isAfter(to)) Text("تاريخ البداية بعد تاريخ النهاية", color = MaterialTheme.colorScheme.error)
    }
    if (reads.any { it.isFailure }) Text("تعذر قراءة بعض الكشوف؛ الإجماليات لا تشملها.", color = MaterialTheme.colorScheme.error)
    SummaryTiles("قيمة الفواتير" to total.toPlainString(), "إجمالي السداد" to paid.toPlainString(), "المتبقي" to (total-paid).toPlainString(), "عدد الفواتير" to rows.size.toString())
    FormGroup("طرق السداد") {
        PaymentMethod.entries.forEach { method ->
            val value = rows.flatMap { it.payments }.filter { it.method == method }.fold(BigDecimal.ZERO) { sum, p -> sum + p.amount }
            DetailLine(when(method) { PaymentMethod.CASH -> "نقدي"; PaymentMethod.FAWRY -> "فوري"; PaymentMethod.OTHER -> "أخرى" }, value.toPlainString())
        }
    }
    SectionTitle("الكشوف (${selected.size})")
    if (selected.isEmpty()) Text("لا توجد كشوف محفوظة خلال الفترة")
    selected.forEach { sheet ->
        FormGroup("كشف " + sheet.number.ifBlank { "بدون رقم" }) {
            DetailLine("التاريخ", sheet.date.toString())
            DetailLine("المندوب", sheet.agentName)
            DetailLine("قيمة الفواتير", sheet.total.toPlainString())
            DetailLine("السداد", sheet.paid.toPlainString())
            DetailLine("المتبقي", sheet.remaining.toPlainString())
        }
    }
}
