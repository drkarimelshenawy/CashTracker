package com.cashtracker.app

import android.app.DatePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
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
    var pdfTarget by remember(context){mutableStateOf<DailySalesReport?>(null)}
    var pdfSignature by remember(context){mutableStateOf<ByteArray?>(null)}
    var outputTarget by remember(context){mutableStateOf<DailySalesReport?>(null)}
    var signature by remember(context){mutableStateOf<ByteArray?>(null)}
    var includeSignature by remember(context){mutableStateOf(true)}
    var pendingImage by remember(context){mutableStateOf<CollectionImageExport.Prepared?>(null)}
    var previewImage by remember(context){mutableStateOf(false)}
    var outputBusy by remember(context){mutableStateOf(false)}
    val outputScope=rememberCoroutineScope()
    fun clearImages(){previewImage=false;pendingImage?.dispose();pendingImage=null;outputBusy=false}
    DisposableEffect(context){onDispose{pendingImage?.dispose()}}
    fun requestOutput(report:DailySalesReport){
        if(outputBusy)return
        signature=runCatching{AgentSignatureStore(context).matching(report.agentName,report.agentCode)}.getOrNull()
        includeSignature=signature!=null
        outputTarget=report
    }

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
        val report=pdfTarget;val sign=pdfSignature;pdfTarget=null;pdfSignature=null
        if(uri!=null&&report!=null)runCatching{
            CashVault.checkActive(context)
            context.contentResolver.openOutputStream(uri,"wt")?.use{DailySalesPdf.write(context,report,it,sign)}?:error("output")
        }.onSuccess{notify("تم حفظ كشف المبيعات PDF")}.onFailure{notify("تعذر حفظ PDF")}
        outputBusy=false
    }
    val imageFilePicker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")){uri->
        val prepared=pendingImage
        if(uri==null||prepared==null)clearImages()
        else outputScope.launch{
            val result=withContext(Dispatchers.IO){runCatching{CollectionImageExport.saveSingle(context,prepared,uri)}}
            clearImages()
            notify(if(result.isSuccess)"تم حفظ صورة كشف المبيعات" else "تعذر حفظ الصورة")
        }
    }
    val imageFolderPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        val prepared=pendingImage
        if(uri==null||prepared==null)clearImages()
        else outputScope.launch{
            val result=withContext(Dispatchers.IO){runCatching{CollectionImageExport.saveAll(context,prepared,uri)}}
            clearImages()
            notify(if(result.isSuccess)"تم حفظ ${result.getOrThrow()} صور في المجلد المحدد" else "تعذر حفظ الصور")
        }
    }
    fun startImages(report:DailySalesReport,sign:ByteArray?){
        outputTarget=null;outputBusy=true
        outputScope.launch{
            val result=withContext(Dispatchers.IO){runCatching{CollectionImageExport.prepareSales(context,report,sign)}}
            result.onSuccess{pendingImage=it;previewImage=true}
                .onFailure{clearImages();notify("تعذر تجهيز صور كشف المبيعات")}
        }
    }
    if(previewImage)pendingImage?.let{prepared->
        CashDocumentImagePreview(prepared,onDismiss={clearImages()},onSave={
            previewImage=false
            runCatching{
                if(prepared.pages==1)imageFilePicker.launch(prepared.baseName+".png") else imageFolderPicker.launch(null)
            }.onFailure{clearImages();notify("تعذر فتح مكان حفظ الصور")}
        })
    }
    outputTarget?.let{r->
        AlertDialog(onDismissRequest={outputTarget=null},title={Text("تصدير وطباعة كشف المبيعات")},
            text={Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("كشف ${r.date} · A4",style=MaterialTheme.typography.titleSmall)
                if(signature!=null)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Checkbox(checked=includeSignature,onCheckedChange={includeSignature=it})
                    Text("إرفاق توقيع المندوب")
                }
                Button(onClick={
                    outputTarget=null
                    runCatching{DailySalesPdf.print(context,r,signature.takeIf{includeSignature})}.onFailure{notify("تعذر تجهيز كشف المبيعات للطباعة")}
                },modifier=Modifier.fillMaxWidth()){Text("معاينة وطباعة")}
                OutlinedButton(onClick={
                    outputTarget=null;pdfTarget=r;pdfSignature=signature.takeIf{includeSignature};outputBusy=true
                    runCatching{exportPdf.launch("CashTracker-Sales-${r.date}.pdf")}
                        .onFailure{pdfTarget=null;pdfSignature=null;outputBusy=false;notify("تعذر فتح مكان حفظ PDF")}
                },modifier=Modifier.fillMaxWidth()){Text("حفظ PDF على الجهاز")}
                OutlinedButton(onClick={startImages(r,signature.takeIf{includeSignature})},modifier=Modifier.fillMaxWidth()){Text("معاينة وحفظ صور PNG")}
            }},confirmButton={TextButton(onClick={outputTarget=null}){Text("إلغاء")}})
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
    val numberResult=remember(context,syncRevision,catalogResult){runCatching{store.productNumbers()}}
    val numbers=numberResult.getOrDefault(emptyMap())
    fun number(p:Product)=numbers[p.id]?:DailySalesPolicy.companyNumber(p.id)
    val queryNumber=DailySalesPolicy.parseProductNumber(query)
    val shownProducts=if(tab==0)report?.rows.orEmpty().map{it.product}else products
    val exactNumber=queryNumber!=null&&shownProducts.any{number(it)==queryNumber}
    fun matches(p:Product)=if(exactNumber)number(p)==queryNumber else CatalogSearch.normalize(p.name).contains(CatalogSearch.normalize(query))
    Column(Modifier.fillMaxSize().padding(horizontal=10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
        if(outputBusy&&!previewImage)LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().heightIn(min=40.dp),horizontalArrangement=Arrangement.spacedBy(2.dp)){
            listOf("كشف اليوم","دليل الأصناف","سجل المبيعات").forEachIndexed{i,t->
                Column(Modifier.weight(1f).clickable(role=Role.Tab){focus.clearFocus();expanded=null;tab=i;query="";group=null},horizontalAlignment=Alignment.CenterHorizontally){
                    Box(Modifier.fillMaxWidth().height(38.dp),contentAlignment=Alignment.Center){
                        Text(t,style=MaterialTheme.typography.labelMedium.copy(fontSize=13.sp),color=if(tab==i)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,fontWeight=if(tab==i)FontWeight.Bold else FontWeight.Normal,maxLines=1)
                    }
                    Box(Modifier.fillMaxWidth().height(2.dp).background(if(tab==i)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
                }
            }
        }
        if(numberResult.isFailure){
            Text("تعذر قراءة أرقام الأصناف؛ لم يتم استبدال البيانات.",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
            return@Column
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
            Row(Modifier.fillMaxWidth().heightIn(min=38.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                Surface(onClick={
                    DatePickerDialog(context,{_,y,m,d->openDate(LocalDate.of(y,m+1,d))},report.date.year,report.date.monthValue-1,report.date.dayOfMonth).show()
                },shape=RoundedCornerShape(7.dp),border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant),color=MaterialTheme.colorScheme.surface){
                    Text(report.date.format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy")),Modifier.padding(horizontal=8.dp,vertical=4.dp),style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold)
                }
                Text("${report.soldCount}/${report.rows.size} مباع",Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary,maxLines=1)
                Text("حفظ تلقائي ✓",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.primary,maxLines=1)
            }
        }
        if(tab==0||tab==1){
            if(tab==1){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically){
                    Button(onClick={addingProduct=true},modifier=Modifier.weight(1f),shape=RoundedCornerShape(8.dp),contentPadding=PaddingValues(4.dp)){Text("إضافة صنف",style=MaterialTheme.typography.labelMedium)}
                    OutlinedButton(onClick={importCatalogue.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","text/csv","text/plain","application/octet-stream"))},modifier=Modifier.weight(1f),shape=RoundedCornerShape(8.dp),contentPadding=PaddingValues(4.dp)){Text("استيراد Excel",style=MaterialTheme.typography.labelMedium)}
                    var menu by remember{mutableStateOf(false)}
                    Box{
                        TextButton(onClick={menu=true},contentPadding=PaddingValues(horizontal=4.dp)){Text("⋮",style=MaterialTheme.typography.titleLarge)}
                        DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                            DropdownMenuItem(text={Text("إضافة قائمة الشركة (86 صنفًا)")},onClick={menu=false;templateConfirm=true})
                        }
                    }
                }
            }
            val colors=MaterialTheme.colorScheme
            Row(Modifier.fillMaxWidth().heightIn(min=40.dp).background(colors.surface,RoundedCornerShape(8.dp)).border(1.dp,colors.outlineVariant,RoundedCornerShape(8.dp)).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Icon(painterResource(R.drawable.ht_search),null,Modifier.size(20.dp),tint=colors.onSurfaceVariant)
                BasicTextField(query,{query=it;expanded=null},singleLine=true,modifier=Modifier.weight(1f).testTag("sales-search"),textStyle=MaterialTheme.typography.bodyMedium.copy(color=colors.onSurface),
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),keyboardActions=KeyboardActions(onSearch={focus.clearFocus()}),
                    decorationBox={inner->Box{if(query.isEmpty())Text("بحث بالرقم أو اسم الصنف أو الوزن",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant);inner()}})
                if(query.isNotEmpty())Text("×",Modifier.clickable(role=Role.Button){query="";expanded=null}.padding(6.dp),color=colors.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                SalesFilter("الكل",group==null){group=null;expanded=null}
                Category.values().forEach{cat->SalesFilter(if(cat==Category.LARGE_SACKS)"شكاير" else cat.label,group==cat){group=cat;expanded=null}}
            }
        }
        if(tab==0&&report!=null){
            val visible=report.rows.filter{row->(group==null||row.product.category==group)&&matches(row.product)&&(!soldOnly||row.quarters>0)}
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text("الأصناف (${visible.size})",modifier=Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold)
                Row(Modifier.clickable{soldOnly=!soldOnly;expanded=null}.heightIn(min=32.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    Box(Modifier.size(18.dp).background(if(soldOnly)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,RoundedCornerShape(3.dp)).border(1.dp,MaterialTheme.colorScheme.outline,RoundedCornerShape(3.dp)),contentAlignment=Alignment.Center){
                        if(soldOnly)Text("✓",color=MaterialTheme.colorScheme.onPrimary,style=MaterialTheme.typography.labelSmall)
                    }
                    Text("المباع فقط",style=MaterialTheme.typography.labelSmall)
                }
            }
            if(report.rows.isEmpty()){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
                    Text("دليل الأصناف فارغ")
                    Button(onClick={templateConfirm=true}){Text("إضافة قائمة الشركة (86 صنفًا)")}
                    TextButton(onClick={tab=1}){Text("إدارة الأصناف")}
                }
            }else LazyColumn(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surface),verticalArrangement=Arrangement.spacedBy(0.dp)){
                items(visible,key={it.product.id}){row->
                    SalesQuantityRow(row,expanded==row.product.id,onOpen={expanded=row.product.id},onClose={expanded=null},onChange={changeQuantity(row.product.id,it)},productNumber=number(row.product))
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical=2.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Button(onClick={focus.clearFocus();expanded=null;val r=reportResult.getOrNull()?:return@Button;if(updateReport(r))notify("تم حفظ كشف المبيعات")},modifier=Modifier.weight(1.2f).heightIn(min=42.dp),shape=RoundedCornerShape(9.dp),contentPadding=PaddingValues(horizontal=5.dp,vertical=4.dp),enabled=report.rows.isNotEmpty()){Text("حفظ الكشف")}
                OutlinedButton(onClick={focus.clearFocus();reportResult.getOrNull()?.let{requestOutput(it)}},modifier=Modifier.weight(1f).heightIn(min=42.dp),shape=RoundedCornerShape(9.dp),contentPadding=PaddingValues(horizontal=5.dp,vertical=4.dp),enabled=report.rows.isNotEmpty()&&!outputBusy){Text("تصدير / طباعة")}
            }
        }else if(tab==1){
            val visible=products.filter{(group==null||it.category==group)&&matches(it)}
            Text("الأصناف (${visible.size})",style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold)
            LazyColumn(Modifier.weight(1f).background(MaterialTheme.colorScheme.surface)){
                items(visible,key={it.id}){p->
                    Row(Modifier.fillMaxWidth().padding(vertical=3.dp,horizontal=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                        SalesNumber(number(p))
                        Column(Modifier.weight(1f)){Text(p.name,style=MaterialTheme.typography.titleSmall);Text(p.category.label+"، "+p.unit().label,style=MaterialTheme.typography.bodySmall)}
                        TextButton(onClick={editProduct=p},contentPadding=PaddingValues(horizontal=4.dp)){Text("تعديل",style=MaterialTheme.typography.labelSmall)}
                        TextButton(onClick={removeProduct=p},contentPadding=PaddingValues(horizontal=4.dp)){Text("حذف",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.error)}
                    }
                    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }else{
            val all=reportList.getOrNull().orEmpty()
            val now=LocalDate.now()
            val visible=all.filter{r->when(period){0->r.date==now;1->!r.date.isBefore(now.minusDays(6))&&!r.date.isAfter(now);2->r.date.year==now.year&&r.date.month==now.month;else->true}}
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                listOf("اليوم","أسبوع","الشهر","الكل").forEachIndexed{i,t->SalesFilter(t,period==i){period=i}}
            }
            val totals=visible.flatMap{it.rows}.filter{it.quarters>0}.groupBy{Triple(it.product.id,it.product.name,it.product.unit())}.map{(k,v)->k to v.sumOf{it.quarters.toLong()}}.sortedBy{it.first.second}
            LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
                item{Text("الكشوف المحفوظة (${visible.size})",style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold)}
                if(reportList.isFailure)item{Text("تعذر قراءة سجل المبيعات",color=MaterialTheme.colorScheme.error)}
                if(visible.isEmpty())item{Text("لا توجد كشوف في الفترة المختارة")}
                items(visible,key={it.agentCode+":"+it.date}){r->Card(Modifier.fillMaxWidth()){
                    Column(Modifier.padding(horizontal=8.dp,vertical=4.dp)){
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                            Text("كشف ${r.date}",Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
                            Text("${r.soldCount} صنف مباع",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.primary)
                        }
                        Text(r.agentName,style=MaterialTheme.typography.bodySmall)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            TextButton(onClick={reportResult=Result.success(r);tab=0;expanded=null;group=null;query=""}){Text("فتح الكشف")}
                            TextButton(onClick={requestOutput(r)},enabled=!outputBusy){Text("تصدير / طباعة")}
                        }
                    }
                }}
                item{Text("إجمالي الكميات لكل صنف ووحدة",style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold)}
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
private fun SalesFilter(label:String,selected:Boolean,onClick:()->Unit){
    val colors=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(7.dp)
    Box(Modifier.heightIn(min=34.dp).background(if(selected)colors.primaryContainer else colors.surface,shape).border(1.dp,if(selected)colors.primary.copy(alpha=.3f) else colors.outlineVariant,shape).clickable(role=Role.Button,onClick=onClick).padding(horizontal=8.dp,vertical=3.dp),contentAlignment=Alignment.Center){
        Text(label,style=MaterialTheme.typography.labelSmall,color=if(selected)colors.onPrimaryContainer else colors.onSurfaceVariant,maxLines=1)
    }
}
@Composable
private fun SalesNumber(number:Int?){
    Text(number?.toString()?:"—",Modifier.widthIn(min=22.dp,max=40.dp).testTag("sales-number-${number?:0}"),style=MaterialTheme.typography.labelSmall.copy(fontSize=11.sp),color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center,maxLines=1)
}
internal fun mixedSalesQuantity(q:Int):String{
    val whole=DailySalesPolicy.whole(q)
    val part=DailySalesPolicy.fraction(q)
    val glyph=listOf("","¼","½","¾")[part]
    return if(part==0)whole.toString() else if(whole==0)glyph else "$whole $glyph"
}
@Composable
internal fun SalesQuantityRow(row:SalesReportRow,expanded:Boolean,onOpen:()->Unit,onClose:()->Unit,onChange:(Int)->Boolean,productNumber:Int?=DailySalesPolicy.companyNumber(row.product.id)) {
    val p=row.product
    val q=row.quarters
    val shape=RoundedCornerShape(7.dp)
    val focus=LocalFocusManager.current
    val requester=remember{FocusRequester()}
    var editing by remember(p.id,expanded){mutableStateOf(TextFieldValue(DailySalesPolicy.whole(q).toString(),TextRange(0,DailySalesPolicy.whole(q).toString().length)))}
    val colors=MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(if(expanded)colors.primaryContainer.copy(alpha=.28f)else colors.surface)){
        Row(Modifier.fillMaxWidth().heightIn(min=51.dp).padding(horizontal=2.dp,vertical=3.dp),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically){
            SalesNumber(productNumber)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(0.dp)){
                Text(p.name,style=MaterialTheme.typography.bodyMedium.copy(fontSize=14.sp,lineHeight=19.sp),fontWeight=FontWeight.SemiBold)
                Text(p.unit().label,style=MaterialTheme.typography.labelSmall.copy(fontSize=11.sp,lineHeight=13.sp),color=colors.onSurfaceVariant)
            }
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr){
                Row(horizontalArrangement=Arrangement.spacedBy(3.dp),verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.size(36.dp,40.dp).background(colors.surfaceVariant,shape).clickable(enabled=DailySalesPolicy.whole(q)>0,role=Role.Button){
                        val next=DailySalesPolicy.changeWhole(p.category,q,-1)
                        if(onChange(next)&&expanded)editing=TextFieldValue(DailySalesPolicy.whole(next).toString())
                    },contentAlignment=Alignment.Center){Text("−",style=MaterialTheme.typography.titleLarge,color=colors.onSurfaceVariant.copy(alpha=if(DailySalesPolicy.whole(q)>0)1f else .4f))}
                    if(expanded){
                        Row(Modifier.width(53.dp).height(40.dp).background(colors.surface,shape).border(2.dp,colors.primary,shape).padding(horizontal=3.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
                            BasicTextField(editing,{value->
                                if(value.text.isEmpty()){if(onChange(DailySalesPolicy.quantity(p.category,0,DailySalesPolicy.fraction(q))))editing=value}
                                else DailySalesPolicy.parseWhole(value.text)?.let{whole->
                                    val next=runCatching{DailySalesPolicy.quantity(p.category,whole,DailySalesPolicy.fraction(q))}.getOrNull()
                                    if(next!=null&&onChange(next))editing=value
                                }
                            },singleLine=true,textStyle=MaterialTheme.typography.titleSmall.copy(textAlign=TextAlign.Center,color=colors.onSurface,fontSize=14.sp),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done),
                                keyboardActions=KeyboardActions(onDone={focus.clearFocus();onClose()}),
                                modifier=Modifier.weight(1f).focusRequester(requester).onFocusChanged{state->if(!state.isFocused&&editing.text.isEmpty())editing=TextFieldValue(DailySalesPolicy.whole(q).toString())}.testTag("sales-whole-${p.id}"))
                            if(DailySalesPolicy.fraction(q)!=0)Text(listOf("","¼","½","¾")[DailySalesPolicy.fraction(q)],style=MaterialTheme.typography.labelSmall,color=colors.primary)
                        }
                        // The fraction strip opens without stealing screen height. The integer field
                        // takes keyboard focus only when the user actually taps/types into it.
                    }else Box(Modifier.width(53.dp).height(40.dp).background(if(q>0)colors.primaryContainer else colors.surface,shape).border(1.dp,colors.outlineVariant,shape).clickable(role=Role.Button,onClick=onOpen).testTag("sales-quantity-${p.id}"),contentAlignment=Alignment.Center){
                        Text(mixedSalesQuantity(q),color=if(q>0)colors.primary else colors.onSurfaceVariant,style=MaterialTheme.typography.titleSmall.copy(fontSize=15.sp),fontWeight=FontWeight.Bold,maxLines=1)
                    }
                    Box(Modifier.size(36.dp,40.dp).background(colors.primaryContainer,shape).clickable(enabled=q<=DailySalesPolicy.MAX_QUARTERS-4,role=Role.Button){
                        val next=DailySalesPolicy.changeWhole(p.category,q,1)
                        if(onChange(next)&&expanded)editing=TextFieldValue(DailySalesPolicy.whole(next).toString())
                    },contentAlignment=Alignment.Center){Text("+",style=MaterialTheme.typography.titleLarge,color=colors.primary,fontWeight=FontWeight.Bold)}
                }
            }
        }
        if(expanded&&p.allowsFractions()){
            Row(Modifier.fillMaxWidth().padding(horizontal=3.dp,vertical=3.dp),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically){
                Text("الكسر",style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                listOf("0","¼","½","¾").forEachIndexed{i,t->
                    val selected=DailySalesPolicy.fraction(q)==i
                    Box(Modifier.weight(1f).height(36.dp).background(if(selected)colors.primaryContainer else colors.surface,shape).border(1.dp,if(selected)colors.primary else colors.outlineVariant,shape).clickable(role=Role.Button){
                        val next=DailySalesPolicy.quantity(p.category,DailySalesPolicy.whole(q),i)
                        if(onChange(next)){focus.clearFocus();onClose()}
                    }.testTag("sales-fraction-${p.id}-$i"),contentAlignment=Alignment.Center){
                        Text(t,style=MaterialTheme.typography.titleSmall,color=if(selected)colors.primary else colors.onSurfaceVariant,fontWeight=FontWeight.Bold)
                    }
                }
            }
        }
        HorizontalDivider(color=colors.outlineVariant.copy(alpha=.7f))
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
        if(products.isEmpty())"فتح كشف المبيعات اليومية"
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
