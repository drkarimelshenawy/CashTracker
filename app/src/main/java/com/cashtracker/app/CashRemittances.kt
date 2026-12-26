package com.cashtracker.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.cashtracker.app.domain.*
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode

internal data class RemittanceTotals(val billed:BigDecimal,val collected:BigDecimal,val customerDue:BigDecimal,val customerCredit:BigDecimal,val remitted:BigDecimal,val pending:BigDecimal,val excess:BigDecimal)
internal fun remittanceTotals(sheets:List<CollectionSheet>):RemittanceTotals {
    fun sum(value:(CollectionSheet)->BigDecimal)=sheets.fold(BigDecimal.ZERO){acc,s->acc+value(s)}
    return RemittanceTotals(sum{it.total},sum{it.paid},sum{it.outstandingCustomers},sum{it.customerCredit},sum{it.remitted},sum{it.pendingRemittance},sum{it.excessRemittance})
}
internal fun parseRemittanceAmount(input:String):BigDecimal? {
    val normalized=buildString{input.trim().forEach{c->append(when(c){in '٠'..'٩'->('0'+(c-'٠'));in '۰'..'۹'->('0'+(c-'۰'));'٫'->'.';else->c})}}
    if(!normalized.matches(Regex("[0-9]+(\\.[0-9]{1,2})?")))return null
    return normalized.toBigDecimalOrNull()?.takeIf{it.signum()>0}
}
@Composable internal fun CashTwoTabs(first:String,second:String,selected:Int,onSelect:(Int)->Unit) {
    Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(12.dp),modifier=Modifier.fillMaxWidth()) {
        Row(Modifier.padding(3.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
            listOf(first,second).forEachIndexed{i,title->
                if(i==selected)Button(onClick={onSelect(i)},modifier=Modifier.weight(1f),shape=RoundedCornerShape(9.dp),contentPadding=PaddingValues(horizontal=4.dp,vertical=8.dp)){Text(title)}
                else TextButton(onClick={onSelect(i)},modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=4.dp,vertical=8.dp)){Text(title,color=MaterialTheme.colorScheme.onSurface)}
            }
        }
    }
}
@Composable internal fun RemittanceBadge(sheet:CollectionSheet) {
    val (text,bg,fg)=when(sheet.remittanceStatus){
        RemittanceStatus.COMPLETE->Triple("✓ تم التوريد بالكامل",MaterialTheme.colorScheme.primaryContainer,MaterialTheme.colorScheme.onPrimaryContainer)
        RemittanceStatus.PARTIAL->Triple("● توريد جزئي",Color(0xFFFFEDC7),Color(0xFF805000))
        RemittanceStatus.NONE->Triple("● لم يتم التوريد",MaterialTheme.colorScheme.errorContainer,MaterialTheme.colorScheme.onErrorContainer)
        RemittanceStatus.EXCESS->Triple("! زيادة توريد",MaterialTheme.colorScheme.errorContainer,MaterialTheme.colorScheme.onErrorContainer)
        RemittanceStatus.NO_COLLECTION->Triple("لا يوجد تحصيل",MaterialTheme.colorScheme.surfaceVariant,MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Surface(color=bg,contentColor=fg,shape=RoundedCornerShape(20.dp)){Text(text,Modifier.padding(horizontal=8.dp,vertical=4.dp),style=MaterialTheme.typography.labelSmall)}
}
@Composable internal fun RemittanceMetrics(sheet:CollectionSheet){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        CompactCashMetric("تم التوريد",cashMoney(sheet.remitted),Modifier.weight(1f),MaterialTheme.colorScheme.primary)
        CompactCashMetric(if(sheet.excessRemittance.signum()>0)"زيادة توريد" else "متبقي للتوريد",cashMoney(if(sheet.excessRemittance.signum()>0)sheet.excessRemittance else sheet.pendingRemittance),Modifier.weight(1f),if(sheet.remittanceBalance.signum()!=0)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    }
}
@Composable internal fun CashRemittanceSummary(sheets:List<CollectionSheet>,report:Boolean){
    val t=remittanceTotals(sheets)
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),colors=CardDefaults.cardColors(containerColor=Color(0xFF102D43),contentColor=Color.White)){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(if(report)"ملخص عام" else "موقف التوريد للشركة",style=MaterialTheme.typography.titleMedium)
            if(report)DetailLineOnNavy("إجمالي الفواتير",cashMoney(t.billed))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                CompactCashMetric("إجمالي التحصيل",cashMoney(t.collected),Modifier.weight(1f),Color.White,Color(0xFFD4E4EC))
                if(report)CompactCashMetric("متبقي على العملاء",cashMoney(t.customerDue),Modifier.weight(1f),Color(0xFFFFD68A),Color(0xFFD4E4EC))
            }
            HorizontalDivider(color=Color(0xFF476177))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                CompactCashMetric("تم التوريد",cashMoney(t.remitted),Modifier.weight(1f),Color(0xFF70E0B6),Color(0xFFD4E4EC))
                CompactCashMetric("متبقي للتوريد",cashMoney(t.pending),Modifier.weight(1f),Color(0xFFFFD68A),Color(0xFFD4E4EC))
            }
            if(t.customerCredit.signum()>0&&report)DetailLineOnNavy("زيادة سداد العملاء",cashMoney(t.customerCredit))
            if(t.excess.signum()>0)DetailLineOnNavy("زيادة توريد تحتاج مراجعة",cashMoney(t.excess))
            if(t.collected.signum()>0){
                val fraction=(t.collected-t.pending).divide(t.collected,4,RoundingMode.HALF_UP).toFloat().coerceIn(0f,1f)
                LinearProgressIndicator(progress={fraction},modifier=Modifier.fillMaxWidth().height(5.dp),color=Color(0xFF70E0B6),trackColor=Color(0xFF476177))
            }
        }
    }
}
@Composable private fun DetailLineOnNavy(label:String,value:String){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){Text(label,Modifier.weight(1f),color=Color(0xFFD4E4EC));Text(value,color=Color.White)}
}
@Composable internal fun CashCurrentCollectionPager(current:CollectionSheet,saved:List<CollectionSheet>,onRemit:(CollectionSheet)->Unit){
    val sheets=listOf(current)+saved.filter{it.id!=current.id}.sortedByDescending{it.date}
    val pager=rememberPagerState(pageCount={sheets.size})
    LaunchedEffect(sheets.size){if(pager.currentPage>=sheets.size)pager.scrollToPage(sheets.lastIndex)}
    HorizontalPager(state=pager,modifier=Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top){page->
        val sheet=sheets[page]
        CashLedgerSummary("فاتورة التحصيل الحالية · "+sheet.number.ifBlank{"بدون رقم"},sheet.total,sheet.paid,sheet.invoices.size,remittance=sheet,onRemit={onRemit(sheet)})
    }
    if(sheets.size>1)Text("${pager.currentPage+1} / ${sheets.size}   •   اسحب للتنقل بين الكشوف",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
}
@Composable internal fun CashRemittanceCard(sheet:CollectionSheet,onOpen:()->Unit,onRemit:()->Unit,onHistory:()->Unit){
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                TextButton(onClick=onOpen,modifier=Modifier.weight(1f),contentPadding=PaddingValues(0.dp)){Text("كشف "+sheet.number)}
                RemittanceBadge(sheet)
            }
            Text(sheet.date.toString()+" · "+sheet.agentName,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            DetailLine("إجمالي الفواتير",cashMoney(sheet.total))
            DetailLine("المحصل",cashMoney(sheet.paid))
            CashDivider();RemittanceMetrics(sheet)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                if(sheet.remittances.isNotEmpty())OutlinedButton(onClick=onHistory,modifier=Modifier.weight(1f),contentPadding=PaddingValues(4.dp)){Text("سجل الوصولات")}
                if(sheet.pendingRemittance.signum()>0)Button(onClick=onRemit,modifier=Modifier.weight(1f),contentPadding=PaddingValues(4.dp)){Text("توريد الكشف")}
            }
        }
    }
}
@Composable internal fun CashRemittanceSection(sheets:List<CollectionSheet>,onOpen:(String)->Unit,onRemit:(CollectionSheet)->Unit,onHistory:(CollectionSheet)->Unit,report:Boolean=false){
    if(!report)CashRemittanceSummary(sheets,false)
    var tab by remember{mutableIntStateOf(0)}
    if(!report)CashTwoTabs("بانتظار التوريد","سجل التوريدات",tab){tab=it}
    if(tab==0){
        val pending=sheets.filter{it.pendingRemittance.signum()>0||it.excessRemittance.signum()>0}
        if(pending.isEmpty())CashEmptyState("لا توجد مبالغ متبقية للتوريد","الكشوف المسجلة لا تحتاج توريدًا إضافيًا.")
        pending.forEach{s->key(s.id){CashRemittanceCard(s,{onOpen(s.id)},{onRemit(s)},{onHistory(s)})}}
        val complete=sheets.filter{it.remittanceStatus==RemittanceStatus.COMPLETE}
        if(complete.isNotEmpty()){
            var expanded by remember{mutableStateOf(!report)}
            TextButton(onClick={expanded=!expanded},modifier=Modifier.fillMaxWidth()){Text("الكشوف المكتملة (${complete.size})  "+if(expanded)"⌄" else "›")}
            if(expanded)complete.forEach{s->key(s.id){CashRemittanceCard(s,{onOpen(s.id)},{onRemit(s)},{onHistory(s)})}}
        }
    }else{
        val rows=sheets.flatMap{s->s.remittances.map{r->s to r}}.sortedByDescending{it.second.date}
        if(rows.isEmpty())CashEmptyState("لا توجد توريدات مسجلة","سجل توريدًا من كشف تحصيل محفوظ.")
        rows.forEach{(s,r)->key(r.id){FormGroup("كشف "+s.number){
            DetailLine("المبلغ",cashMoney(r.amount));DetailLine("التاريخ",r.date.toString())
            TextButton(onClick={onHistory(s)}){Text("عرض الوصل وإدارة التوريد")}
        }}}
    }
}
@Composable internal fun CashRemitDialog(sheet:CollectionSheet,onDismiss:()->Unit,onSave:(BigDecimal,Uri)->Unit){
    val context=LocalCashVault.current
    var amount by androidx.compose.runtime.saveable.rememberSaveable(sheet.id){mutableStateOf(sheet.pendingRemittance.toPlainString())}
    var uriText by androidx.compose.runtime.saveable.rememberSaveable(sheet.id){mutableStateOf<String?>(null)}
    val uri=uriText?.let(Uri::parse)
    var cameraPath by androidx.compose.runtime.saveable.rememberSaveable(sheet.id){mutableStateOf<String?>(null)}
    val cameraFile=cameraPath?.let(::File)
    var error by remember(sheet.id){mutableStateOf("")}
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){if(it!=null){uriText=it.toString();error=""}}
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
        val f=cameraFile
        if(ok&&f!=null&&f.length()>0){uriText=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".receipts",f).toString();error=""}
        else{f?.delete();cameraPath=null}
    }
    val value=parseRemittanceAmount(amount)
    val valid=value!=null&&value<=sheet.pendingRemittance
    val after=if(valid)sheet.pendingRemittance-value!! else sheet.pendingRemittance
    AlertDialog(onDismissRequest={cameraFile?.delete();onDismiss()},title={Text("توريد الكشف "+sheet.number)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            DetailLine("إجمالي التحصيل",cashMoney(sheet.paid));DetailLine("تم التوريد سابقًا",cashMoney(sheet.remitted))
            DetailLine("متبقي للتوريد",cashMoney(sheet.pendingRemittance))
            OutlinedTextField(amount,{amount=it;error=""},label={Text("مبلغ التوريد")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth(),isError=!valid)
            Text(if(!valid)"أدخل مبلغًا موجبًا لا يتجاوز المتبقي" else if(after.signum()==0)"✓ تم التوريد بالكامل بعد الحفظ" else "متبقي بعد الحفظ: "+cashMoney(after),color=if(valid)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            Text(if(uri==null)"صورة وصل التوريد" else "✓ تم اختيار صورة الوصل")
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                OutlinedButton(onClick={pick.launch(arrayOf("image/jpeg","image/png","image/webp"))},modifier=Modifier.weight(1f),contentPadding=PaddingValues(4.dp)){Text("اختيار صورة")}
                OutlinedButton(onClick={
                    runCatching{
                        cameraFile?.delete();uriText=null
                        val f=File.createTempFile("remit-",".jpg",File(context.cacheDir,"receipt-camera").apply{mkdirs()})
                        cameraPath=f.path;camera.launch(androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".receipts",f))
                    }.onFailure{error="تعذر فتح الكاميرا"}
                },modifier=Modifier.weight(1f),contentPadding=PaddingValues(4.dp)){Text("تصوير")}
            }
            if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton(enabled=valid&&uri!=null,onClick={runCatching{onSave(value!!,uri!!);cameraFile?.delete()}.onFailure{error="تعذر حفظ التوريد؛ راجع المبلغ والصورة"}}){Text("حفظ")}},dismissButton={TextButton(onClick={cameraFile?.delete();onDismiss()}){Text("إلغاء")}})
}
@Composable internal fun CashRemittanceHistory(sheet:CollectionSheet,receiptStore:ReceiptStore,onPreview:(File)->Unit,onDelete:(String)->Unit,onDismiss:()->Unit){
    var deleting by remember{mutableStateOf<CompanyRemittance?>(null)}
    var error by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=onDismiss,title={Text("توريدات كشف "+sheet.number)},text={
        Column(Modifier.heightIn(max=380.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            RemittanceMetrics(sheet)
            if(sheet.remittances.isEmpty())Text("لا توجد توريدات")
            sheet.remittances.asReversed().forEach{r->key(r.id){
                FormGroup(cashMoney(r.amount)){
                    DetailLine("تاريخ التوريد",r.date.toString())
                    val receipts=remember(r.id){receiptStore.list(r.id)}
                    if(receipts.isEmpty())Text("لا توجد صورة محفوظة")
                    receipts.forEach{f->TextButton(onClick={onPreview(f)}){Text("عرض الوصل")}}
                    TextButton(onClick={deleting=r}){Text("حذف التوريد",color=MaterialTheme.colorScheme.error)}
                }
            }}
            if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton(onClick=onDismiss){Text("إغلاق")}})
    deleting?.let{r->AlertDialog(onDismissRequest={deleting=null},title={Text("تأكيد حذف التوريد")},text={Text("هل تريد حذف توريد "+cashMoney(r.amount)+" وصورة وصله نهائيًا؟ يعود المبلغ للمتبقي للتوريد دون المساس بتحصيل العملاء.")},confirmButton={TextButton(onClick={runCatching{onDelete(r.id)}.onSuccess{deleting=null}.onFailure{error="تعذر إتمام حذف التوريد";deleting=null}}){Text("حذف",color=MaterialTheme.colorScheme.error)}},dismissButton={TextButton(onClick={deleting=null}){Text("إلغاء")}})}
}
