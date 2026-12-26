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
internal fun CashReports(savedIds: List<String>, store: CollectionStore, revision:Long=0L, onOpen:(String)->Unit) {
    val reads = remember(savedIds,revision) { savedIds.map { runCatching { store.read(it) } } }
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
    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
        Column(Modifier.padding(9.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
            listOf(listOf(0,1,2),listOf(3,4)).forEach{indices->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    indices.forEach{i->FilterChip(selected=i==period,onClick={period=i},label={Text(labels[i],style=MaterialTheme.typography.labelMedium)},modifier=Modifier.weight(1f))}
                }
            }
            if(range!=null)Text(range.first.toString()+"  —  "+range.second.toString(),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (period == 4) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateField("من", from.toString(), { from = LocalDate.parse(it) }, true, Modifier.weight(1f))
            DateField("إلى", to.toString(), { to = LocalDate.parse(it) }, true, Modifier.weight(1f))
        }
        if (from.isAfter(to)) Text("تاريخ البداية بعد تاريخ النهاية", color = MaterialTheme.colorScheme.error)
    }
    if (reads.any { it.isFailure }) Text("تعذر قراءة بعض الكشوف؛ الإجماليات لا تشملها.", color = MaterialTheme.colorScheme.error)
    CashLedgerSummary("ملخص الفترة",total,paid,rows.size)
    FormGroup("تفصيل السداد حسب الطريقة") {
        val payments=rows.flatMap { it.payments }
        PaymentMethod.entries.forEach { method ->
            val value=payments.filter { it.method==method }.fold(BigDecimal.ZERO){sum,p->sum+p.amount}
            DetailLine(when(method){PaymentMethod.CASH->"نقدي";PaymentMethod.FAWRY->"فوري";PaymentMethod.OTHER->"أخرى"},cashMoney(value))
            if(paid.signum()>0)LinearProgressIndicator(progress={value.divide(paid,4,java.math.RoundingMode.HALF_UP).toFloat().coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth().height(4.dp))
        }
    }
    SectionTitle("الكشوف ("+selected.size+")")
    if(selected.isEmpty())CashEmptyState("لا توجد كشوف محفوظة خلال الفترة","غيّر الفترة أو احفظ كشفًا جديدًا.")
    selected.forEach { sheet -> key(sheet.id){CashSavedSheetCard(sheet){onOpen(sheet.id)}} }
}
