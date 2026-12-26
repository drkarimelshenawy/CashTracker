package com.cashtracker.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import com.cashtracker.app.domain.CollectionSheet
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
internal fun CashReports(savedIds: List<String>, store: CollectionStore, revision:Long=0L, onOpen:(String)->Unit,onRemit:(CollectionSheet)->Unit={},onHistory:(CollectionSheet)->Unit={}) {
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
    val paid = rows.fold(BigDecimal.ZERO) { sum, row -> sum + row.paid }
    // The workspace header owns the title. A single horizontal row keeps the
    // daily/period filters reachable without pushing the actual reports down.
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().testTag("report-period-row"),
        horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically){
        labels.forEachIndexed{i,label->
            val active=period==i
            val colors=MaterialTheme.colorScheme
            Surface(color=if(active)colors.primaryContainer else colors.surface,shape=RoundedCornerShape(9.dp),
                border=BorderStroke(1.dp,if(active)colors.primary else colors.outlineVariant),
                modifier=Modifier.heightIn(min=44.dp).selectable(selected=active,role=Role.RadioButton,onClick={period=i}).testTag("report-period-"+i)){
                Box(Modifier.padding(horizontal=11.dp,vertical=7.dp),contentAlignment=Alignment.Center){
                    Text(label,style=MaterialTheme.typography.labelMedium,fontWeight=if(active)FontWeight.SemiBold else FontWeight.Normal,
                        color=if(active)colors.onPrimaryContainer else colors.onSurface,maxLines=1)
                }
            }
        }
    }
    if(range!=null&&period!=4){
        val rangeText=if(range.first==range.second)range.first.toString() else range.first.toString()+"  —  "+range.second.toString()
        Text(rangeText,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (period == 4) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateField("من", from.toString(), { from = LocalDate.parse(it) }, true, Modifier.weight(1f))
            DateField("إلى", to.toString(), { to = LocalDate.parse(it) }, true, Modifier.weight(1f))
        }
        if (from.isAfter(to)) Text("تاريخ البداية بعد تاريخ النهاية", color = MaterialTheme.colorScheme.error)
    }
    if (reads.any { it.isFailure }) Text("تعذر قراءة بعض الكشوف؛ الإجماليات لا تشملها.", color = MaterialTheme.colorScheme.error)
    CashRemittanceSummary(selected,true)
    var tab by remember{mutableIntStateOf(0)}
    CashTwoTabs("متبقي للتحصيل","متبقي للتوريد",tab){tab=it}
    if(tab==0){
        val pending=selected.filter{it.outstandingCustomers.signum()>0}
        CompactReportSectionTitle("متبقي للتحصيل",cashMoney(remittanceTotals(selected).customerDue))
        if(pending.isEmpty())Text("لا توجد مبالغ متبقية للتحصيل؛ كل فواتير الفترة مسددة أو لا توجد فواتير.",
            style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        pending.forEach{sheet->key(sheet.id){
            var expanded by remember{mutableStateOf(true)}
            val colors=MaterialTheme.colorScheme
            Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp),colors=CardDefaults.cardColors(containerColor=colors.surface),border=BorderStroke(1.dp,colors.outlineVariant)){
                Column(Modifier.padding(horizontal=9.dp,vertical=5.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                    Row(Modifier.fillMaxWidth().heightIn(min=44.dp).clickable(role=Role.Button,onClick={expanded=!expanded}).padding(vertical=2.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        Text("كشف "+sheet.number+"  "+if(expanded)"⌄" else "›",Modifier.weight(1f),
                            style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold,color=colors.primary)
                        Text(cashMoney(sheet.outstandingCustomers),style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.SemiBold,
                            color=colors.error,textAlign=TextAlign.End)
                    }
                    if(expanded){
                        sheet.invoices.filter{it.remaining.signum()>0}.groupBy{it.customer.id}.values.forEach{invoices->
                            val name=invoices.first().customer.name
                            val due=invoices.fold(BigDecimal.ZERO){sum,i->sum+i.remaining}
                            CashDivider()
                            Row(Modifier.fillMaxWidth().heightIn(min=44.dp).clickable(role=Role.Button,onClick={onOpen(sheet.id)}).padding(vertical=3.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)){
                                    Text(name,style=MaterialTheme.typography.bodyMedium,color=colors.onSurface)
                                    Text(invoices.joinToString("، "){"فاتورة "+it.number},style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                                }
                                Text(cashMoney(due),style=MaterialTheme.typography.bodyMedium,color=colors.error,textAlign=TextAlign.End)
                            }
                        }
                    }
                }
            }
        }}
    }else{
        CompactReportSectionTitle("متبقي للتوريد",cashMoney(remittanceTotals(selected).pending))
        CashRemittanceSection(selected,onOpen,onRemit,onHistory,report=true)
    }
    var methods by remember{mutableStateOf(false)}
    TextButton(onClick={methods=!methods},modifier=Modifier.fillMaxWidth().heightIn(min=44.dp),contentPadding=PaddingValues(horizontal=4.dp,vertical=4.dp)){
        Text("تفصيل التحصيل حسب الطريقة  "+if(methods)"⌄" else "›",style=MaterialTheme.typography.labelMedium)
    }
    if(methods)FormGroup("تفصيل التحصيل حسب الطريقة") {
        val payments=rows.flatMap { it.payments }
        PaymentMethod.entries.forEach { method ->
            val value=payments.filter { it.method==method }.fold(BigDecimal.ZERO){sum,p->sum+p.amount}
            DetailLine(when(method){PaymentMethod.CASH->"نقدي";PaymentMethod.FAWRY->"فوري";PaymentMethod.OTHER->"أخرى"},cashMoney(value))
            if(paid.signum()>0)LinearProgressIndicator(progress={value.divide(paid,4,java.math.RoundingMode.HALF_UP).toFloat().coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth().height(4.dp))
        }
    }
}

@Composable private fun CompactReportSectionTitle(label:String,value:String){
    Row(Modifier.fillMaxWidth().padding(vertical=2.dp),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold)
        Text(value,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.error,textAlign=TextAlign.End)
    }
}
