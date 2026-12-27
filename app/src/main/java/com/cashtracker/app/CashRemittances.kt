package com.cashtracker.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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
    val colors=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
        listOf(first,second).forEachIndexed{i,title->
            val active=i==selected
            Surface(color=if(active)colors.primaryContainer else colors.surface,shape=RoundedCornerShape(9.dp),
                border=BorderStroke(1.dp,if(active)colors.primary else colors.outlineVariant),
                modifier=Modifier.weight(1f).heightIn(min=44.dp).selectable(selected=active,role=Role.Tab,onClick={onSelect(i)})){
                Box(Modifier.fillMaxWidth().padding(horizontal=4.dp,vertical=7.dp),contentAlignment=Alignment.Center){
                    Text(title,style=MaterialTheme.typography.labelMedium,fontWeight=if(active)FontWeight.SemiBold else FontWeight.Normal,
                        color=if(active)colors.onPrimaryContainer else colors.onSurface,textAlign=TextAlign.Center)
                }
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
    val light=Color(0xFFD4E4EC)
    val gold=Color(0xFFFFD68A)
    val green=Color(0xFF70E0B6)
    val divider=Color(0xFF476177)
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp),colors=CardDefaults.cardColors(containerColor=Color(0xFF102D43),contentColor=Color.White)){
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=8.dp)){
            val availableWidth=maxWidth
            val stacked=availableWidth<235.dp||androidx.compose.ui.platform.LocalDensity.current.fontScale>1.3f
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                if(report&&!stacked){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                        Text("ملخص عام",style=MaterialTheme.typography.titleSmall)
                        Text("إجمالي الفواتير: "+cashMoney(t.billed),Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,color=light,textAlign=TextAlign.End)
                    }
                }else{
                    Text(if(report)"ملخص عام" else "موقف التوريد للشركة",style=MaterialTheme.typography.titleSmall)
                    if(report)DetailLineOnNavy("إجمالي الفواتير",cashMoney(t.billed))
                }
                if(report&&!stacked){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        RemittanceCompactMetric("إجمالي التحصيل",cashMoney(t.collected),Modifier.weight(1f),Color.White,light)
                        RemittanceCompactMetric("متبقي على العملاء",cashMoney(t.customerDue),Modifier.weight(1f),gold,light)
                    }
                }else{
                    RemittanceCompactMetric("إجمالي التحصيل",cashMoney(t.collected),Modifier.fillMaxWidth(),Color.White,light)
                    if(report)RemittanceCompactMetric("متبقي على العملاء",cashMoney(t.customerDue),Modifier.fillMaxWidth(),gold,light)
                }
                HorizontalDivider(color=divider)
                val pendingColor=if(t.pending.signum()>0)gold else green
                if(stacked){
                    RemittanceCompactMetric("تم التوريد",cashMoney(t.remitted),Modifier.fillMaxWidth(),green,light)
                    RemittanceCompactMetric("متبقي للتوريد",cashMoney(t.pending),Modifier.fillMaxWidth(),pendingColor,light)
                }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    RemittanceCompactMetric("تم التوريد",cashMoney(t.remitted),Modifier.weight(1f),green,light)
                    RemittanceCompactMetric("متبقي للتوريد",cashMoney(t.pending),Modifier.weight(1f),pendingColor,light)
                }
                if(t.customerCredit.signum()>0&&report)DetailLineOnNavy("زيادة سداد العملاء",cashMoney(t.customerCredit))
                if(t.excess.signum()>0)DetailLineOnNavy("زيادة توريد تحتاج مراجعة",cashMoney(t.excess))
                if(t.collected.signum()>0){
                    // Use the existing per-sheet pending total; surplus on one sheet must not cover another.
                    val fraction=(t.collected-t.pending).divide(t.collected,4,RoundingMode.HALF_UP).toFloat().coerceIn(0f,1f)
                    val label="تغطية التحصيل بالتوريد "+(fraction*100).toInt()+"%"
                    if(stacked||availableWidth<295.dp){
                        Text(label,style=MaterialTheme.typography.labelSmall,color=light)
                        LinearProgressIndicator(progress={fraction},modifier=Modifier.fillMaxWidth().height(4.dp),color=green,trackColor=divider)
                    }else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                        Text(label,style=MaterialTheme.typography.labelSmall,color=light)
                        LinearProgressIndicator(progress={fraction},modifier=Modifier.weight(1f).height(4.dp),color=green,trackColor=divider)
                    }
                }
            }
        }
    }
}
@Composable private fun RemittanceCompactMetric(label:String,value:String,modifier:Modifier,ink:Color,muted:Color){
    Column(modifier,verticalArrangement=Arrangement.spacedBy(1.dp)){
        Text(label,style=MaterialTheme.typography.labelSmall,color=muted)
        Text(value,style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.SemiBold,color=ink)
    }
}
@Composable private fun DetailLineOnNavy(label:String,value:String){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.labelSmall,color=Color(0xFFD4E4EC))
        Text(value,style=MaterialTheme.typography.labelMedium,color=Color.White,textAlign=TextAlign.End)
    }
}
@Composable internal fun CashCurrentCollectionPager(current:CollectionSheet,saved:List<CollectionSheet>,onRemit:(CollectionSheet)->Unit){
    val sheets=listOf(current)+saved.filter{it.id!=current.id}.sortedByDescending{it.date}
    val pager=rememberPagerState(pageCount={sheets.size})
    LaunchedEffect(sheets.size){if(pager.currentPage>=sheets.size)pager.scrollToPage(sheets.lastIndex)}
    HorizontalPager(state=pager,modifier=Modifier.fillMaxWidth().testTag("home-collection-pager"),verticalAlignment=Alignment.Top){page->
        val sheet=sheets[page]
        CashLedgerSummary("فاتورة التحصيل الحالية · "+sheet.number.ifBlank{"بدون رقم"},sheet.total,sheet.paid,sheet.invoices.size,remittance=sheet,onRemit={onRemit(sheet)})
    }
    if(sheets.size>1)Text("${pager.currentPage+1} / ${sheets.size}   •   اسحب للتنقل بين الكشوف",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
}
@Composable internal fun CashRemittanceCard(sheet:CollectionSheet,onOpen:()->Unit,onRemit:()->Unit,onHistory:()->Unit){
    val colors=MaterialTheme.colorScheme
    val remitLabel=if(sheet.excessRemittance.signum()>0)"زيادة توريد" else "متبقي للتوريد"
    val remitValue=cashMoney(if(sheet.excessRemittance.signum()>0)sheet.excessRemittance else sheet.pendingRemittance)
    val remitColor=if(sheet.remittanceBalance.signum()!=0)colors.error else colors.primary
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp),colors=CardDefaults.cardColors(containerColor=colors.surface),border=BorderStroke(1.dp,colors.outlineVariant)){
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=9.dp,vertical=7.dp)){
            val stacked=maxWidth<250.dp||androidx.compose.ui.platform.LocalDensity.current.fontScale>1.3f
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    Column(Modifier.weight(1f).heightIn(min=44.dp).clickable(role=Role.Button,onClick=onOpen).padding(end=4.dp),verticalArrangement=Arrangement.Center){
                        Text("كشف "+sheet.number+"  ‹",style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold,color=colors.primary)
                        Text(sheet.date.toString()+" · "+sheet.agentName,style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                    }
                    if(!stacked)RemittanceBadge(sheet)
                }
                if(stacked)RemittanceBadge(sheet)
                if(stacked){
                    DetailLine("إجمالي الفواتير",cashMoney(sheet.total))
                    DetailLine("المحصل",cashMoney(sheet.paid))
                }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    RemittanceCompactMetric("إجمالي الفواتير",cashMoney(sheet.total),Modifier.weight(1f),colors.onSurface,colors.onSurfaceVariant)
                    RemittanceCompactMetric("المحصل",cashMoney(sheet.paid),Modifier.weight(1f),colors.primary,colors.onSurfaceVariant)
                }
                CashDivider()
                if(stacked){
                    DetailLine("تم التوريد",cashMoney(sheet.remitted))
                    DetailLine(remitLabel,remitValue)
                }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    RemittanceCompactMetric("تم التوريد",cashMoney(sheet.remitted),Modifier.weight(1f),colors.primary,colors.onSurfaceVariant)
                    RemittanceCompactMetric(remitLabel,remitValue,Modifier.weight(1f),remitColor,colors.onSurfaceVariant)
                }
                val hasHistory=sheet.remittances.isNotEmpty()
                val canRemit=sheet.pendingRemittance.signum()>0
                if(hasHistory||canRemit){
                    if(stacked){
                        if(hasHistory)OutlinedButton(onClick=onHistory,modifier=Modifier.fillMaxWidth(),contentPadding=PaddingValues(4.dp)){Text("سجل الوصولات",style=MaterialTheme.typography.labelMedium)}
                        if(canRemit)Button(onClick=onRemit,modifier=Modifier.fillMaxWidth(),contentPadding=PaddingValues(4.dp)){Text("توريد الكشف",style=MaterialTheme.typography.labelMedium)}
                    }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                        if(hasHistory)OutlinedButton(onClick=onHistory,modifier=Modifier.weight(1f).heightIn(min=44.dp),contentPadding=PaddingValues(4.dp)){Text("سجل الوصولات",style=MaterialTheme.typography.labelMedium)}
                        if(canRemit)Button(onClick=onRemit,modifier=Modifier.weight(1f).heightIn(min=44.dp),contentPadding=PaddingValues(4.dp)){Text("توريد الكشف",style=MaterialTheme.typography.labelMedium)}
                    }
                }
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
        if(pending.isEmpty()){
            if(report)Text("لا توجد مبالغ متبقية للتوريد؛ الكشوف المسجلة لا تحتاج توريدًا إضافيًا.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            else CashEmptyState("لا توجد مبالغ متبقية للتوريد","الكشوف المسجلة لا تحتاج توريدًا إضافيًا.")
        }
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
/** Decode only a bounded preview; the original URI is still used by the receipt store. */
internal fun decodeRemittancePreview(context:android.content.Context,uri:Uri):android.graphics.Bitmap {
    CashVault.checkActive(context)
    val resolver=context.contentResolver
    require(resolver.getType(uri) in setOf("image/jpeg","image/png","image/webp"))
    val bitmap=if(android.os.Build.VERSION.SDK_INT>=28){
        android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(resolver,uri)){decoder,info,_->
            val size=info.size
            require(size.width>0&&size.height>0)
            val scale=minOf(1.0,1600.0/maxOf(size.width,size.height))
            decoder.setTargetSize((size.width*scale).toInt().coerceAtLeast(1),(size.height*scale).toInt().coerceAtLeast(1))
            decoder.allocator=android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }else{
        val bounds=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
        requireNotNull(resolver.openInputStream(uri)).use{android.graphics.BitmapFactory.decodeStream(it,null,bounds)}
        require(bounds.outWidth>0&&bounds.outHeight>0)
        var sample=1
        while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1600)sample*=2
        requireNotNull(requireNotNull(resolver.openInputStream(uri)).use{
            android.graphics.BitmapFactory.decodeStream(it,null,android.graphics.BitmapFactory.Options().apply{inSampleSize=sample})
        })
    }
    try{CashVault.checkActive(context);return bitmap}catch(e:Exception){bitmap.recycle();throw e}
}
private data class RemittancePreviewResult(val bitmap:android.graphics.Bitmap?)
@Composable internal fun CashRemitDialog(sheet:CollectionSheet,onDismiss:()->Unit,onSave:(BigDecimal,Uri)->Unit){
    val context=LocalCashVault.current
    var amount by androidx.compose.runtime.saveable.rememberSaveable(sheet.id){mutableStateOf(sheet.pendingRemittance.toPlainString())}
    var uriText by androidx.compose.runtime.saveable.rememberSaveable(sheet.id){mutableStateOf<String?>(null)}
    val uri=uriText?.let(Uri::parse)
    var cameraPath by androidx.compose.runtime.saveable.rememberSaveable(sheet.id){mutableStateOf<String?>(null)}
    var selectedCameraPath by androidx.compose.runtime.saveable.rememberSaveable(sheet.id){mutableStateOf<String?>(null)}
    var selectionRevision by androidx.compose.runtime.saveable.rememberSaveable(sheet.id){mutableIntStateOf(0)}
    var error by remember(sheet.id){mutableStateOf("")}
    var expanded by remember(sheet.id){mutableStateOf(false)}
    fun discardSelection(){selectedCameraPath?.let{File(it).delete()};selectedCameraPath=null;uriText=null;expanded=false;selectionRevision++}
    fun cleanup(){cameraPath?.let{File(it).delete()};cameraPath=null;discardSelection()}
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){selected->
        if(selected!=null){discardSelection();uriText=selected.toString();error=""}
    }
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
        val f=cameraPath?.let(::File)
        cameraPath=null
        if(ok&&f!=null&&f.length()>0){
            runCatching{androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".receipts",f)}
                .onSuccess{selected->discardSelection();selectedCameraPath=f.path;uriText=selected.toString();error=""}
                .onFailure{f.delete();error="تعذر قراءة الصورة"}
        }else f?.delete()
    }
    val preview=key(context,sheet.id,uriText,selectionRevision){
        val loaded by produceState<RemittancePreviewResult?>(initialValue=null){
            if(uri!=null)value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                RemittancePreviewResult(runCatching{decodeRemittancePreview(context,uri)}.getOrNull())
            }
        }
        loaded
    }
    val bitmap=preview?.bitmap
    val value=parseRemittanceAmount(amount)
    val valid=value!=null&&value<=sheet.pendingRemittance
    val after=if(valid)sheet.pendingRemittance-value!! else sheet.pendingRemittance
    AlertDialog(onDismissRequest={cleanup();onDismiss()},title={Text("توريد الكشف "+sheet.number)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            DetailLine("إجمالي التحصيل",cashMoney(sheet.paid));DetailLine("تم التوريد سابقًا",cashMoney(sheet.remitted))
            DetailLine("متبقي للتوريد",cashMoney(sheet.pendingRemittance))
            OutlinedTextField(amount,{amount=it;error=""},label={Text("مبلغ التوريد")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth(),isError=!valid)
            Text(if(!valid)"أدخل مبلغًا موجبًا لا يتجاوز المتبقي" else if(after.signum()==0)"✓ تم التوريد بالكامل بعد الحفظ" else "متبقي بعد الحفظ: "+cashMoney(after),color=if(valid)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            Text(if(bitmap!=null)"✓ معاينة وصل التوريد" else "صورة وصل التوريد")
            if(uri!=null){
                when{
                    bitmap!=null->{
                        Surface(shape=RoundedCornerShape(12.dp),border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant),color=MaterialTheme.colorScheme.surface,modifier=Modifier.fillMaxWidth().clickable{expanded=true}){
                            Image(bitmap.asImageBitmap(),contentDescription="معاينة وصل التوريد، اضغط للتكبير",modifier=Modifier.fillMaxWidth().height(126.dp).padding(6.dp),contentScale=ContentScale.Fit)
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            TextButton(onClick={expanded=true}){Text("تكبير الصورة")}
                            TextButton(onClick={discardSelection();error=""}){Text("إزالة الصورة",color=MaterialTheme.colorScheme.error)}
                        }
                    }
                    preview==null->Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp);Text("جاري تحميل المعاينة…")
                    }
                    else->Text("تعذر عرض الصورة، اختر صورة أخرى.",color=MaterialTheme.colorScheme.error)
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                OutlinedButton(onClick={pick.launch(arrayOf("image/jpeg","image/png","image/webp"))},modifier=Modifier.weight(1f),contentPadding=PaddingValues(4.dp)){Text(if(uri==null)"اختيار صورة" else "تغيير الصورة")}
                OutlinedButton(onClick={
                    runCatching{
                        cameraPath?.let{File(it).delete()}
                        val f=File.createTempFile("remit-",".jpg",File(context.cacheDir,"receipt-camera").apply{mkdirs()})
                        cameraPath=f.path;camera.launch(androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".receipts",f))
                    }.onFailure{cameraPath?.let{File(it).delete()};cameraPath=null;error="تعذر فتح الكاميرا"}
                },modifier=Modifier.weight(1f),contentPadding=PaddingValues(4.dp)){Text("تصوير")}
            }
            if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton(enabled=valid&&uri!=null&&bitmap!=null,onClick={runCatching{onSave(value!!,uri!!);cleanup()}.onFailure{error="تعذر حفظ التوريد؛ راجع المبلغ والصورة"}}){Text("حفظ")}},dismissButton={TextButton(onClick={cleanup();onDismiss()}){Text("إلغاء")}})
    if(expanded&&bitmap!=null)AlertDialog(onDismissRequest={expanded=false},title={Text("وصل التوريد")},text={
        Image(bitmap.asImageBitmap(),contentDescription="صورة وصل التوريد",modifier=Modifier.fillMaxWidth().heightIn(max=520.dp),contentScale=ContentScale.Fit)
    },confirmButton={TextButton(onClick={expanded=false}){Text("إغلاق")}})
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
