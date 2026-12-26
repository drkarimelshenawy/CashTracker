package com.cashtracker.app

import android.app.DatePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.util.UUID
import com.cashtracker.app.DailySalesPolicy.Category
import com.cashtracker.app.DailySalesPolicy.Product

@Composable
internal fun CashDailySalesScreen(agentName:String,agentCode:String,syncRevision:Long,notify:(String)->Unit) {
    val context=LocalCashVault.current
    val store=remember(context){DailySalesStore(context)}
    val focus=LocalFocusManager.current
    var tab by remember{mutableIntStateOf(0)}
    var query by remember{mutableStateOf("")}
    var group by remember{mutableStateOf<Category?>(null)}
    var soldOnly by remember{mutableStateOf(false)}
    var expanded by remember{mutableStateOf<String?>(null)}
    var catalogResult by remember(context,syncRevision){mutableStateOf(runCatching{store.catalogOrInitialize()})}
    var reportResult by remember(context,agentName,agentCode,syncRevision){mutableStateOf(runCatching{
        catalogResult.getOrThrow()
        if(agentName.isBlank()||agentCode.isBlank())null else store.open(agentName,agentCode,LocalDate.now())
    })}
    var reportList by remember(syncRevision){mutableStateOf(runCatching{store.reports()})}
    var editProduct by remember{mutableStateOf<Product?>(null)}
    var addingProduct by remember{mutableStateOf(false)}
    var removeProduct by remember{mutableStateOf<Product?>(null)}
    var importPending by remember{mutableStateOf<List<Product>?>(null)}
    var templateConfirm by remember{mutableStateOf(false)}
    var period by remember{mutableIntStateOf(2)}
    var pdfTarget by remember{mutableStateOf<DailySalesReport?>(null)}

    fun updateReport(r:DailySalesReport):Boolean {
        return runCatching{store.save(r)}.onSuccess{saved->
            reportResult=Result.success(saved);reportList=reportList.map{list->(list.filterNot{it.agentCode==saved.agentCode&&it.date==saved.date}+saved).sortedByDescending{it.date}}
        }.onFailure{notify("تعذر حفظ المبيعات؛ لم يتم استبدال الكشف. أعد فتحه للمراجعة.")}.isSuccess
    }
    fun changeQuantity(productId:String,newValue:Int):Boolean{
        val r=reportResult.getOrNull()?:return false
        val old=r.rows.firstOrNull{it.product.id==productId}?:return false
        if(!DailySalesPolicy.valid(old.product.category,newValue))return false
        if(old.quarters==newValue)return true
        return updateReport(r.copy(rows=r.rows.map{if(it.product.id==productId)it.copy(quarters=newValue)else it}))
    }
    fun openDate(date:LocalDate){
        if(agentName.isBlank()||agentCode.isBlank()){notify("أكمل بيانات المندوب أولًا");return}
        focus.clearFocus();expanded=null
        reportResult=runCatching{store.open(agentName,agentCode,date)}
        tab=0
    }
    fun refreshCatalog(next:List<Product>){
        val old=catalogResult.getOrNull()?:return
        runCatching{store.saveCatalog(next,old)}.onSuccess{
            catalogResult=runCatching{store.catalog()}
            val r=reportResult.getOrNull()
            if(r!=null && r.agentCode==agentCode&&r.date==LocalDate.now())reportResult=runCatching{store.open(agentName,agentCode,r.date)}
        }.onFailure{notify("تعذر حفظ دليل الأصناف؛ لم تُستبدل البيانات")}
    }
    val importCatalogue=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)runCatching{context.contentResolver.openInputStream(uri)!!.use{DailySalesImport.products(it)}}.onSuccess{
            importPending=it
        }.onFailure{notify("تعذر قراءة قائمة Excel أو CSV. استخدم أعمدة اسم الصنف والتصنيف والعلامة التجارية.")}
    }
    val exportPdf=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")){uri->
        val report=pdfTarget;pdfTarget=null
        if(uri!=null&&report!=null)runCatching{
            context.contentResolver.openOutputStream(uri)?.use{DailySalesPdf.write(context,report,it)}?:error("output")
        }.onSuccess{notify("تم حفظ كشف المبيعات PDF")}.onFailure{notify("تعذر حفظ PDF")}
    }
    fun print(report:DailySalesReport){
        runCatching{DailySalesPdf.print(context,report)}.onFailure{notify("تعذر تجهيز كشف المبيعات للطباعة")}
    }
    fun export(report:DailySalesReport){
        pdfTarget=report;exportPdf.launch("CashTracker-Sales-${report.date}.pdf")
    }
    if(templateConfirm)AlertDialog(onDismissRequest={templateConfirm=false},title={Text("إضافة قائمة الشركة الجاهزة؟")},text={Text("تضم 86 صنفًا بقواعد الوحدات والكسور المعتمدة. لن تُستبدل أي أصناف حالية أو كشوف قديمة.")},confirmButton={TextButton(onClick={
        templateConfirm=false;val old=catalogResult.getOrNull().orEmpty()
        val ids=old.map{it.id}.toSet();val names=old.map{CatalogSearch.normalize(it.name)}.toSet()
        refreshCatalog(old+DailySalesCatalog.companyTemplate().filter{it.id !in ids&&CatalogSearch.normalize(it.name) !in names})
    }){Text("إضافة")}},dismissButton={TextButton(onClick={templateConfirm=false}){Text("إلغاء")}})
    importPending?.let{pending->AlertDialog(onDismissRequest={importPending=null},title={Text("إضافة ${pending.size} صنفًا؟")},text={Text("ستُضاف الأسماء الجديدة فقط؛ الأصناف والكشوف السابقة محفوظة.")},confirmButton={TextButton(onClick={
        val old=catalogResult.getOrNull().orEmpty()
        val names=old.map{CatalogSearch.normalize(it.name)}.toSet()
        refreshCatalog(old+pending.filter{CatalogSearch.normalize(it.name) !in names});importPending=null
    }){Text("إضافة")}},dismissButton={TextButton(onClick={importPending=null}){Text("إلغاء")}})}
    removeProduct?.let{p->AlertDialog(onDismissRequest={removeProduct=null},title={Text("إزالة الصنف من الدليل؟")},text={Text("سيُزال «${p.name}» من دليل الأصناف فقط، ولن تتغير الكشوف السابقة.")},confirmButton={TextButton(onClick={refreshCatalog(catalogResult.getOrNull().orEmpty().filter{it.id!=p.id});removeProduct=null}){Text("إزالة",color=MaterialTheme.colorScheme.error)}},dismissButton={TextButton(onClick={removeProduct=null}){Text("إلغاء")}})}
    if(addingProduct||editProduct!=null)SalesProductDialog(editProduct,onDismiss={addingProduct=false;editProduct=null},onSave={p->
        val old=catalogResult.getOrNull().orEmpty()
        if(old.any{it.id!=p.id&&CatalogSearch.normalize(it.name)==CatalogSearch.normalize(p.name)})notify("هذا الصنف موجود بالفعل")
        else {
            refreshCatalog(if(old.any{it.id==p.id})old.map{if(it.id==p.id)p else it}else old+p)
            addingProduct=false;editProduct=null
        }
    })
    val products=catalogResult.getOrNull().orEmpty()
    val report=reportResult.getOrNull()
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
            listOf("كشف اليوم","دليل الأصناف","سجل المبيعات").forEachIndexed{i,t->
                if(tab==i)Button(onClick={},modifier=Modifier.weight(1f).heightIn(min=44.dp),contentPadding=PaddingValues(horizontal=3.dp)){Text(t,style=MaterialTheme.typography.labelMedium,maxLines=1)}
                else OutlinedButton(onClick={focus.clearFocus();expanded=null;tab=i;query="";group=null},modifier=Modifier.weight(1f).heightIn(min=44.dp),contentPadding=PaddingValues(horizontal=3.dp)){Text(t,style=MaterialTheme.typography.labelMedium,maxLines=1)}
            }
        }
        if(catalogResult.isFailure){
            Text("تعذر قراءة دليل الأصناف؛ لن يتم استبداله تلقائيًا.",color=MaterialTheme.colorScheme.error)
            return@Column
        }
        if(tab==0&&reportResult.isFailure){
            Text("تعذر قراءة كشف المبيعات؛ لم يتم استبدال البيانات.",color=MaterialTheme.colorScheme.error)
            return@Column
        }
        if(tab==0&&report==null){
            Text("أكمل بيانات اسم وكود المندوب أولًا من الإعدادات")
            return@Column
        }
        if(tab==0&&report!=null){
            Surface(color=MaterialTheme.colorScheme.primary,shape=RoundedCornerShape(14.dp)){
                Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Text("كشف ${report.date}",color=MaterialTheme.colorScheme.onPrimary,modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                        OutlinedButton(onClick={
                            DatePickerDialog(context,{_,y,m,d->openDate(LocalDate.of(y,m+1,d))},report.date.year,report.date.monthValue-1,report.date.dayOfMonth).show()
                        },border=BorderStroke(1.dp,MaterialTheme.colorScheme.onPrimary.copy(alpha=.7f)),contentPadding=PaddingValues(horizontal=10.dp)){Text("التاريخ",color=MaterialTheme.colorScheme.onPrimary)}
                    }
                    Text("${report.soldCount} من ${report.rows.size} صنفًا مباعًا",color=MaterialTheme.colorScheme.onPrimary,style=MaterialTheme.typography.headlineSmall)
                    Text("المندوب: ${report.agentName} • حفظ تلقائي",color=MaterialTheme.colorScheme.onPrimary.copy(alpha=.85f),style=MaterialTheme.typography.bodySmall)
                }
            }
        }
        if(tab==0||tab==1){
            if(tab==1){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    Button(onClick={addingProduct=true},modifier=Modifier.weight(1f)){Text("إضافة صنف")}
                    OutlinedButton(onClick={importCatalogue.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","text/csv","text/plain","application/octet-stream"))},modifier=Modifier.weight(1f)){Text("استيراد Excel")}
                }
                TextButton(onClick={templateConfirm=true},modifier=Modifier.fillMaxWidth()){Text("إضافة قائمة الشركة الجاهزة (86 صنفًا)")}
            }
            OutlinedTextField(query,{query=it;expanded=null},singleLine=true,placeholder={Text("بحث باسم الصنف أو الوزن")},modifier=Modifier.fillMaxWidth(),leadingIcon={Icon(painterResource(R.drawable.ht_search),null)})
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                FilterChip(selected=group==null,onClick={group=null;expanded=null},label={Text("الكل")})
                Category.values().forEach{cat->FilterChip(selected=group==cat,onClick={group=cat;expanded=null},label={Text(cat.label)})}
            }
        }
        if(tab==0&&report!=null){
            val visible=report.rows.filter{row->(group==null||row.product.category==group)&&CatalogSearch.normalize(row.product.name).contains(CatalogSearch.normalize(query))&&(!soldOnly||row.quarters>0)}
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text("الأصناف (${visible.size})",modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                Checkbox(soldOnly,{soldOnly=it;expanded=null});Text("المباع فقط",style=MaterialTheme.typography.labelSmall)
            }
            if(report.rows.isEmpty()){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
                    Text("دليل الأصناف فارغ")
                    Button(onClick={templateConfirm=true}){Text("إضافة قائمة الشركة (86 صنفًا)")}
                    TextButton(onClick={tab=1}){Text("إدارة الأصناف")}
                }
            }else LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
                items(visible,key={it.product.id}){row->
                    SalesQuantityRow(row,expanded==row.product.id,onOpen={expanded=row.product.id},onClose={expanded=null},onChange={changeQuantity(row.product.id,it)})
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Button(onClick={focus.clearFocus();expanded=null;val r=reportResult.getOrNull()?:return@Button;if(updateReport(r))notify("تم حفظ كشف المبيعات")},modifier=Modifier.weight(1f),enabled=report.rows.isNotEmpty()){Text("حفظ الكشف")}
                OutlinedButton(onClick={focus.clearFocus();reportResult.getOrNull()?.let{print(it)}},modifier=Modifier.weight(1f),enabled=report.rows.isNotEmpty()){Text("طباعة / PDF")}
            }
        }else if(tab==1){
            val visible=products.filter{(group==null||it.category==group)&&CatalogSearch.normalize(it.name).contains(CatalogSearch.normalize(query))}
            Text("الأصناف (${visible.size})",style=MaterialTheme.typography.titleMedium)
            LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                items(visible,key={it.id}){p->OutlinedCard(Modifier.fillMaxWidth()){
                    Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){Text(p.name,style=MaterialTheme.typography.titleSmall);Text(p.category.label+"، "+p.unit().label,style=MaterialTheme.typography.bodySmall)}
                        TextButton(onClick={editProduct=p},contentPadding=PaddingValues(horizontal=6.dp)){Text("تعديل")}
                        TextButton(onClick={removeProduct=p},contentPadding=PaddingValues(horizontal=6.dp)){Text("حذف",color=MaterialTheme.colorScheme.error)}
                    }
                }}
            }
        }else{
            val all=reportList.getOrNull().orEmpty()
            val now=LocalDate.now()
            val visible=all.filter{r->when(period){0->r.date==now;1->!r.date.isBefore(now.minusDays(6))&&!r.date.isAfter(now);2->r.date.year==now.year&&r.date.month==now.month;else->true}}
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                listOf("اليوم","أسبوع","الشهر","الكل").forEachIndexed{i,t->FilterChip(selected=period==i,onClick={period=i},label={Text(t)})}
            }
            val totals=visible.flatMap{it.rows}.filter{it.quarters>0}.groupBy{Triple(it.product.id,it.product.name,it.product.unit())}.map{(k,v)->k to v.sumOf{it.quarters.toLong()}}.sortedBy{it.first.second}
            LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
                item{Text("الكشوف المحفوظة (${visible.size})",style=MaterialTheme.typography.titleMedium)}
                if(reportList.isFailure)item{Text("تعذر قراءة سجل المبيعات",color=MaterialTheme.colorScheme.error)}
                if(visible.isEmpty())item{Text("لا توجد كشوف في الفترة المختارة")}
                items(visible,key={it.agentCode+":"+it.date}){r->Card(Modifier.fillMaxWidth()){
                    Column(Modifier.padding(12.dp)){
                        Text("كشف ${r.date}",style=MaterialTheme.typography.titleMedium);Text(r.agentName+" • ${r.soldCount} صنفًا مباعًا",style=MaterialTheme.typography.bodySmall)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            TextButton(onClick={reportResult=Result.success(r);tab=0;expanded=null;group=null;query=""}){Text("فتح الكشف")}
                            TextButton(onClick={print(r)}){Text("طباعة")}
                            TextButton(onClick={export(r)}){Text("حفظ PDF")}
                        }
                    }
                }}
                item{Text("إجمالي الكميات لكل صنف ووحدة",style=MaterialTheme.typography.titleMedium)}
                items(totals){(k,q)->
                    Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
                        Text(k.second,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                        val value=(q/4).toString()+listOf("",".25",".5",".75")[(q%4).toInt()]
                        Text(value+" "+k.third.label,color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SalesQuantityRow(row:SalesReportRow,expanded:Boolean,onOpen:()->Unit,onClose:()->Unit,onChange:(Int)->Boolean) {
    val p=row.product
    val q=row.quarters
    val shape=RoundedCornerShape(10.dp)
    val focus=LocalFocusManager.current
    val requester=remember{FocusRequester()}
    var editing by remember(p.id,expanded){mutableStateOf(TextFieldValue(DailySalesPolicy.whole(q).toString(),TextRange(0,DailySalesPolicy.whole(q).toString().length)))}
    val colors=MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(),shape=shape,color=if(expanded)colors.primaryContainer.copy(alpha=.45f)else colors.surface,border=BorderStroke(1.dp,colors.outlineVariant)){
        Column(Modifier.padding(8.dp)){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text(p.name,style=MaterialTheme.typography.titleSmall);Text(p.unit().label,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)}
                CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr){
                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically){
                        OutlinedButton(onClick={
                            val next=DailySalesPolicy.changeWhole(p.category,q,-1)
                            if(onChange(next)&&expanded)editing=TextFieldValue(DailySalesPolicy.whole(next).toString())
                        },enabled=DailySalesPolicy.whole(q)>0,modifier=Modifier.size(39.dp,43.dp),contentPadding=PaddingValues(0.dp)){Text("−")}
                        if(expanded){
                            Box(Modifier.width(60.dp).height(43.dp).background(colors.surface,shape).border(2.dp,colors.primary,shape),contentAlignment=Alignment.Center){
                                BasicTextField(editing,{value->
                                    if(value.text.isEmpty()){if(onChange(DailySalesPolicy.quantity(p.category,0,DailySalesPolicy.fraction(q))))editing=value}
                                    else DailySalesPolicy.parseWhole(value.text)?.let{whole->
                                        val next=runCatching{DailySalesPolicy.quantity(p.category,whole,DailySalesPolicy.fraction(q))}.getOrNull()
                                        if(next!=null&&onChange(next))editing=value
                                    }
                                },singleLine=true,textStyle=MaterialTheme.typography.titleMedium.copy(textAlign=TextAlign.Center,color=colors.onSurface),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done),
                                    keyboardActions=KeyboardActions(onDone={focus.clearFocus();onClose()}),
                                    modifier=Modifier.fillMaxWidth().focusRequester(requester).onFocusChanged{state->if(!state.isFocused&&editing.text.isEmpty())editing=TextFieldValue(DailySalesPolicy.whole(q).toString())}.testTag("sales-whole-${p.id}"))
                            }
                            LaunchedEffect(p.id){requester.requestFocus()}
                        }else OutlinedButton(onClick=onOpen,modifier=Modifier.width(60.dp).height(43.dp).testTag("sales-quantity-${p.id}"),contentPadding=PaddingValues(0.dp),colors=ButtonDefaults.outlinedButtonColors(containerColor=if(q>0)colors.primaryContainer else colors.surface)){Text(DailySalesPolicy.decimal(q),color=colors.primary,style=MaterialTheme.typography.titleMedium)}
                        Button(onClick={
                            val next=DailySalesPolicy.changeWhole(p.category,q,1)
                            if(onChange(next)&&expanded)editing=TextFieldValue(DailySalesPolicy.whole(next).toString())
                        },enabled=q<=DailySalesPolicy.MAX_QUARTERS-4,modifier=Modifier.size(39.dp,43.dp),contentPadding=PaddingValues(0.dp)){Text("+")}
                    }
                }
            }
            if(expanded&&p.allowsFractions()){
                Row(Modifier.fillMaxWidth().padding(top=4.dp),verticalAlignment=Alignment.CenterVertically){
                    Text("اختر الكسر",Modifier.weight(1f),style=MaterialTheme.typography.labelSmall)
                    Text(DailySalesPolicy.spoken(p,q)+" ("+DailySalesPolicy.decimal(q)+")",style=MaterialTheme.typography.labelSmall,color=colors.primary)
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    listOf("بدون كسر","¼ ربع","½ نصف","¾ ثلاثة أرباع").forEachIndexed{i,t->
                        val click:()->Unit={val next=DailySalesPolicy.quantity(p.category,DailySalesPolicy.whole(q),i);if(onChange(next)){focus.clearFocus();onClose()}}
                        if(DailySalesPolicy.fraction(q)==i)Button(onClick=click,modifier=Modifier.weight(1f).heightIn(min=40.dp).testTag("sales-fraction-${p.id}-$i"),contentPadding=PaddingValues(2.dp)){Text(t,style=MaterialTheme.typography.labelSmall,textAlign=TextAlign.Center)}
                        else OutlinedButton(onClick=click,modifier=Modifier.weight(1f).heightIn(min=40.dp).testTag("sales-fraction-${p.id}-$i"),contentPadding=PaddingValues(2.dp)){Text(t,style=MaterialTheme.typography.labelSmall,textAlign=TextAlign.Center)}
                    }
                }
            }
        }
    }
}

@Composable
private fun SalesProductDialog(existing:Product?,onDismiss:()->Unit,onSave:(Product)->Unit){
    var name by remember(existing?.id){mutableStateOf(existing?.name.orEmpty())}
    var brand by remember(existing?.id){mutableStateOf(existing?.brand.orEmpty())}
    var category by remember(existing?.id){mutableStateOf(existing?.category?:Category.PULSES)}
    var menu by remember{mutableStateOf(false)}
    AlertDialog(onDismissRequest=onDismiss,title={Text(if(existing==null)"إضافة صنف" else "تعديل الصنف")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(name,{if(it.length<=160)name=it},label={Text("اسم الصنف والوزن")},singleLine=true)
            OutlinedTextField(brand,{if(it.length<=60)brand=it},label={Text("العلامة التجارية (اختياري)")},singleLine=true)
            Box{
                OutlinedButton(onClick={menu=true},modifier=Modifier.fillMaxWidth()){Text(category.label)}
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                    Category.values().forEach{cat->DropdownMenuItem(text={Text(cat.label)},onClick={category=cat;menu=false})}
                }
            }
            Text("الوحدة: "+category.unit.label+if(category.increment==1)" • تقبل الأرباع" else " • أعداد صحيحة فقط",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={TextButton(enabled=name.isNotBlank(),onClick={onSave(Product(existing?.id?:UUID.randomUUID().toString(),name,brand,category,if(existing!=null&&category==existing.category)existing.printGroup else category.label,""))}){Text("حفظ")}},dismissButton={TextButton(onClick=onDismiss){Text("إلغاء")}})
}

/** Sales is an independent Home entry. Reading the status never creates or writes a sheet. */
@Composable
internal fun CashDailySalesHomeCard(agentName:String,agentCode:String,syncRevision:Long,enabled:Boolean,onOpen:()->Unit){
    val context=LocalCashVault.current
    val today=LocalDate.now()
    val state=remember(context,agentName,agentCode,syncRevision,today){runCatching{
        val store=DailySalesStore(context)
        val products=store.catalog()
        if(products.isEmpty())"ابدأ بإضافة قائمة الأصناف"
        else if(agentName.isBlank()||agentCode.isBlank())"أكمل بيانات المندوب"
        else {
            val report=store.open(agentName,agentCode,today)
            "${report.soldCount} من ${report.rows.size} صنفًا مباعًا اليوم"
        }
    }}
    SalesHomeCard(state.getOrElse{"تعذر قراءة حالة المبيعات"},enabled,onOpen)
}

@Composable
internal fun SalesHomeCard(subtitle:String,enabled:Boolean,onOpen:()->Unit){
    val colors=MaterialTheme.colorScheme
    OutlinedCard(onClick=onOpen,enabled=enabled,modifier=Modifier.fillMaxWidth().testTag("home-sales-card"),shape=RoundedCornerShape(15.dp),border=BorderStroke(1.dp,colors.primary.copy(alpha=.35f)),colors=CardDefaults.outlinedCardColors(containerColor=colors.surface)){
        Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Box(Modifier.size(44.dp).background(colors.primaryContainer,RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){
                Icon(painterResource(R.drawable.ht_box),null,Modifier.size(25.dp),tint=colors.primary)
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                Text("المبيعات اليومية",style=MaterialTheme.typography.titleMedium)
                Text(subtitle,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
            }
            Surface(color=colors.primaryContainer,shape=RoundedCornerShape(9.dp)){
                Text("فتح الكشف",Modifier.padding(horizontal=9.dp,vertical=7.dp),style=MaterialTheme.typography.labelMedium,color=colors.onPrimaryContainer)
            }
        }
    }
}
