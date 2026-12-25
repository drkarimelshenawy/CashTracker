package com.cashtracker.app

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import java.util.UUID
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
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
            val prefs = remember { getSharedPreferences("cashtracker_appearance", MODE_PRIVATE) }
            var dark by remember { mutableStateOf(prefs.getBoolean("dark", false)) }
            SideEffect {
                val style = if(dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT,android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle=style,navigationBarStyle=style)
            }
            MaterialTheme(colorScheme=cashColors(dark),typography=cashTypography(),shapes=Shapes(small=RoundedCornerShape(10.dp),medium=RoundedCornerShape(16.dp),large=RoundedCornerShape(22.dp))) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
                        CollectionEditor { dark = !dark; prefs.edit().putBoolean("dark",dark).apply() }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollectionEditor(toggleAppearance:()->Unit) {
    val context = LocalContext.current
    val store = remember(context) { CollectionStore(context) }
    val customerStore = remember(context) { CustomerStore(context) }
    var customers by remember { mutableStateOf(runCatching { customerStore.read() }.getOrDefault(emptyList())) }
    val draftStore = remember(context) { DraftStore(context) }
    val restored = remember { runCatching { draftStore.read() } }
    val initial = restored.getOrNull()
    var sheetId by remember { mutableStateOf(initial?.sheet?.id ?: UUID.randomUUID().toString()) }
    var sheetNumber by remember { mutableStateOf(initial?.sheet?.number ?: "") }
    var date by remember { mutableStateOf(initial?.sheet?.date ?: LocalDate.now()) }
    var savedIds by remember { mutableStateOf(store.ids()) }
    var notice by remember { mutableStateOf(if(restored.isFailure) "تعذر استعادة المسودة؛ لن يتم استبدالها تلقائياً" else "") }
    // Representative profile is not the header of a historical collection.
    val agentPrefs = remember(context) { context.getSharedPreferences("cashtracker_agent_profile", android.content.Context.MODE_PRIVATE) }
    var defaultAgent by remember { mutableStateOf(agentPrefs.getString("name", null) ?: initial?.sheet?.agentName.orEmpty()) }
    var defaultCode by remember { mutableStateOf(agentPrefs.getString("code", null) ?: initial?.sheet?.agentCode.orEmpty()) }
    LaunchedEffect(Unit) {
        if (!agentPrefs.contains("name") && defaultAgent.isNotBlank() && defaultCode.isNotBlank()) {
            agentPrefs.edit().putString("name",defaultAgent).putString("code",defaultCode).apply()
        }
    }
    var agent by remember { mutableStateOf(initial?.sheet?.agentName?.takeIf { it.isNotBlank() } ?: defaultAgent) }
    var code by remember { mutableStateOf(initial?.sheet?.agentCode?.takeIf { it.isNotBlank() } ?: defaultCode) }
    var customer by remember { mutableStateOf(initial?.customer ?: "") }
    var number by remember { mutableStateOf(initial?.invoice ?: "") }
    var amount by remember { mutableStateOf(initial?.amount ?: "") }
    var method by remember { mutableStateOf(initial?.method?.let { runCatching { PaymentMethod.valueOf(it) }.getOrNull() } ?: PaymentMethod.CASH) }
    var reference by remember { mutableStateOf(initial?.reference ?: "") }
    var paid by remember { mutableStateOf(initial?.paid ?: "") }
    var error by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    val invoices = remember { mutableStateListOf<Invoice>().apply { addAll(initial?.sheet?.invoices.orEmpty()) } }
    val sheet = CollectionSheet(id = sheetId, number = sheetNumber, agentCode = code, agentName = agent, date = date, invoices = invoices.toList())
    val draft = CollectionDraft(sheet,customer,number,amount,paid,method.name,reference,notes)
    LaunchedEffect(draft) {
        if (restored.isSuccess) runCatching { draftStore.save(draft) }.onFailure { notice = "تعذر حفظ المسودة" }
    }
    val receiptStore = remember(context) { ReceiptStore(context) }
    var receiptPayment by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var editInvoice by remember { mutableStateOf<Invoice?>(null) }
    editInvoice?.let { old ->
        var editedNumber by remember(old.id) { mutableStateOf(old.number) }
        var editedAmount by remember(old.id) { mutableStateOf(old.amount.toPlainString()) }
        var editedNotes by remember(old.id) { mutableStateOf(old.notes) }
        var editError by remember(old.id) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { editInvoice = null }, title = { Text("تعديل الفاتورة") },
            text = { Column {
                OutlinedTextField(editedNumber,{ editedNumber = it },label = { Text("رقم الفاتورة") })
                OutlinedTextField(editedAmount,{ editedAmount = it },label = { Text("قيمة الفاتورة") })
                OutlinedTextField(editedNotes,{ editedNotes = it },label = { Text("الملاحظات") })
                Text(editError)
            } }, confirmButton = { TextButton(onClick = {
                runCatching {
                    val i = invoices.indexOfFirst { it.id == old.id }; require(i >= 0)
                    val current = invoices[i]
                    val updated = current.copy(number = editedNumber.trim(),amount = editedAmount.toBigDecimal(),notes = editedNotes.trim())
                    require(invoices.none { it.id != updated.id && it.customer.id == updated.customer.id && it.number == updated.number })
                    invoices[i] = updated
                }.onSuccess { editInvoice = null }.onFailure { editError = "راجع البيانات أو رقم الفاتورة المكرر" }
            }) { Text("حفظ") } }, dismissButton = { TextButton(onClick = { editInvoice = null }) { Text("إلغاء") } })
    }
    var editPayment by remember { mutableStateOf<Pair<String,Payment>?>(null) }
    editPayment?.let { (invoiceId, old) ->
        var value by remember(old.id) { mutableStateOf(old.amount.toPlainString()) }
        var ref by remember(old.id) { mutableStateOf(old.reference) }
        var err by remember(old.id) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { editPayment = null }, title = { Text("تعديل دفعة السداد") },
            text = { Column {
                OutlinedTextField(value,{ value = it },label = { Text("المبلغ") })
                OutlinedTextField(ref,{ ref = it },label = { Text("الرقم المرجعي") })
                Text(err)
            } }, confirmButton = { TextButton(onClick = {
                runCatching {
                    val i = invoices.indexOfFirst { it.id == invoiceId }; require(i >= 0)
                    val current = invoices[i]
                    require(current.payments.any { it.id == old.id })
                    val updated = old.copy(amount = value.toBigDecimal(),reference = ref.trim())
                    require(updated.reference.isBlank() || current.payments.none { it.id != old.id && it.method == old.method && it.reference == updated.reference })
                    invoices[i] = current.copy(payments = current.payments.map { if(it.id == old.id) updated else it })
                }.onSuccess { editPayment = null }.onFailure { err = "راجع المبلغ والرقم المرجعي" }
            }) { Text("حفظ") } }, dismissButton = { TextButton(onClick = { editPayment = null }) { Text("إلغاء") } })
    }
    var pendingDelete by remember { mutableStateOf<Pair<String,String?>?>(null) }
    pendingDelete?.let { (invoiceId,paymentId) ->
        AlertDialog(onDismissRequest = { pendingDelete = null }, title = { Text("تأكيد الحذف") },
            text = { Text("سيتم حذف السجل من الكشف وإعادة حساب الإجماليات. المرفقات الأصلية ستظل محفوظة محلياً.") },
            confirmButton = { TextButton(onClick = {
                val i = invoices.indexOfFirst { it.id == invoiceId }
                if(i >= 0) {
                    if(paymentId == null) invoices.removeAt(i)
                    else invoices[i] = invoices[i].copy(payments = invoices[i].payments.filterNot { it.id == paymentId })
                }
                pendingDelete = null
            }) { Text("حذف") } }, dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("إلغاء") } })
    }
    var additionalPayment by remember { mutableStateOf<String?>(null) }
    additionalPayment?.let { id ->
        var extraAmount by remember(id) { mutableStateOf("") }
        var extraReference by remember(id) { mutableStateOf("") }
        var extraMethod by remember(id) { mutableStateOf(PaymentMethod.CASH) }
        var extraError by remember(id) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { additionalPayment = null }, title = { Text("إضافة دفعة سداد") },
            text = { Column {
                OutlinedTextField(extraAmount,{ extraAmount = it },label = { Text("المبلغ") })
                PaymentMethod.entries.forEach { m ->
                    FilterChip(selected = extraMethod == m,onClick = { extraMethod = m },label = { Text(when(m) {
                        PaymentMethod.CASH -> "نقدي"
                        PaymentMethod.FAWRY -> "فوري"
                        PaymentMethod.OTHER -> "أخرى"
                    }) })
                }
                OutlinedTextField(extraReference,{ extraReference = it },label = { Text("الرقم المرجعي") })
                Text(extraError)
            } }, confirmButton = { TextButton(onClick = {
                runCatching {
                    val i = invoices.indexOfFirst { it.id == id }
                    require(i >= 0)
                    val old = invoices[i]
                    val p = Payment(amount = extraAmount.toBigDecimal(),method = extraMethod,reference = extraReference.trim())
                    require(p.reference.isBlank() || old.payments.none { it.method == p.method && it.reference == p.reference })
                    invoices[i] = old.copy(payments = old.payments + p)
                }.onSuccess { additionalPayment = null }.onFailure { extraError = "راجع المبلغ والرقم المرجعي" }
            }) { Text("إضافة") } }, dismissButton = { TextButton(onClick = { additionalPayment = null }) { Text("إلغاء") } })
    }
    var previewFile by remember { mutableStateOf<File?>(null) }
    previewFile?.let { file ->
        var page by remember(file) { mutableIntStateOf(0) }
        val count = remember(file) { runCatching { ReceiptPreview.pageCount(file) }.getOrDefault(0) }
        val bitmap = remember(file,page) { runCatching { ReceiptPreview.render(file,page) }.getOrNull() }
        DisposableEffect(bitmap) { onDispose { bitmap?.recycle() } }
        AlertDialog(onDismissRequest = { previewFile = null }, title = { Text("معاينة الإيصال") },
            text = { Column {
                if(bitmap != null) Image(bitmap.asImageBitmap(), contentDescription = "الإيصال", modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp))
                else Text("تعذر عرض الإيصال")
                if(count > 1) Row {
                    TextButton(onClick = { page-- }, enabled = page > 0) { Text("السابق") }
                    Text("${page+1} / $count")
                    TextButton(onClick = { page++ }, enabled = page+1 < count) { Text("التالي") }
                }
            } }, confirmButton = { TextButton(onClick = { previewFile = null }) { Text("إغلاق") } })
    }
    var receiptRevision by remember { mutableIntStateOf(0) }
    val pickReceipt = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val paymentId = receiptPayment
        if (uri != null && paymentId != null) {
            runCatching { receiptStore.add(paymentId, uri) }
                .onSuccess { receiptRevision++; notice = "تم حفظ الإيصال" }
                .onFailure { notice = "تعذر حفظ الإيصال" }
        }
        receiptPayment = null
    }
    var cameraPath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = cameraPath?.let { File(it) }
        val paymentId = receiptPayment
        try {
            if(success && file != null && paymentId != null) {
                val uri = androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".receipts",file)
                receiptStore.add(paymentId,uri)
                receiptRevision++
                notice = "تم حفظ صورة الإيصال"
            }
        } catch(e: Exception) { notice = "تعذر حفظ صورة الإيصال" }
        finally { file?.delete(); cameraPath = null; receiptPayment = null }
    }
    var backupPassword by remember { mutableStateOf("") }
    var cloudBusy by remember { mutableStateOf(false) }
    var cloudRestore by remember { mutableStateOf(false) }
    val activity = context as ComponentActivity
    val driveSession = remember(activity) { GoogleDriveSession(activity) }
    fun runCloud(token: String) {
        val restore = cloudRestore
        val password = backupPassword
        if (!restore) {
            val saved = runCatching { draftStore.save(draft); store.save(sheet) }
            if (saved.isFailure) { cloudBusy = false; notice = "تعذر حفظ البيانات"; return }
        }
        Thread {
            val result = runCatching {
                val encrypted = File.createTempFile("cloud-", ".ctbackup", context.cacheDir)
                val zip = File.createTempFile("cloud-", ".zip", context.cacheDir)
                try {
                    val drive = DriveBackupStore(token)
                    if (restore) {
                        drive.downloadLatest(encrypted)
                        encrypted.inputStream().use { input -> zip.outputStream().use { BackupCrypto.decrypt(input,it,password) } }
                        zip.inputStream().use { BackupRestore.restore(context,it) }
                    } else {
                        zip.outputStream().use { BackupExport.write(context,it) }
                        zip.inputStream().use { input -> encrypted.outputStream().use { BackupCrypto.encrypt(input,it,password) } }
                        drive.upload(encrypted)
                    }
                } finally { encrypted.delete(); zip.delete() }
            }
            activity.runOnUiThread {
                cloudBusy = false
                if (result.isSuccess) {
                    notice = if (restore) "تمت الاستعادة من Google Drive" else "تم رفع النسخة المشفرة إلى Google Drive"
                    if (restore) activity.recreate()
                } else notice = "تعذر تنفيذ العملية على Google Drive؛ تحقق من الاتصال وكلمة المرور وتعارض البيانات"
            }
        }.start()
    }
    val driveConsent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            runCatching { driveSession.complete(result.data) }.onSuccess { runCloud(it) }.onFailure { cloudBusy = false; notice = "تعذر تفويض Google Drive" }
        } else { cloudBusy = false; notice = "تم إلغاء التفويض" }
    }
    fun startCloud(restore: Boolean) {
        cloudRestore = restore
        cloudBusy = true
        driveSession.authorize({ runCloud(it) }, { pending ->
            driveConsent.launch(androidx.activity.result.IntentSenderRequest.Builder(pending.intentSender).build())
        }, { cloudBusy = false; notice = "تعذر الاتصال بحساب Google" })
    }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if(uri != null) runCatching {
            draftStore.save(draft)
            store.save(sheet)
            val temp = File.createTempFile("backup-", ".zip",context.cacheDir)
            try {
                temp.outputStream().use { BackupExport.write(context,it) }
                requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { out ->
                    temp.inputStream().use { BackupCrypto.encrypt(it,out,backupPassword) }
                }
            } finally { temp.delete() }
        }.onSuccess { notice = "تم تصدير النسخة الاحتياطية" }.onFailure { notice = "تعذر تصدير النسخة الاحتياطية" }
    }
    val restoreBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri != null) runCatching {
            val temp = File.createTempFile("restore-", ".zip",context.cacheDir)
            try {
                requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                    temp.outputStream().use { BackupCrypto.decrypt(input,it,backupPassword) }
                }
                temp.inputStream().use { BackupRestore.restore(context,it) }
            } finally { temp.delete() }
        }.onSuccess { count ->
            savedIds = store.ids()
            customers = customerStore.read()
            notice = "تمت استعادة " + count + " ملف. أعد فتح التطبيق لاستعادة المسودة."
            (context as? android.app.Activity)?.recreate()
        }.onFailure { notice = "تعذرت الاستعادة: الملف غير صالح أو توجد بيانات مختلفة بالفعل" }
    }
    var includeReceipts by remember(sheetId) { mutableStateOf(false) }
    var exportSheet by remember { mutableStateOf<CollectionSheet?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val snapshot = exportSheet
        if (uri != null && snapshot != null) {
            runCatching {
                val bytes = java.io.ByteArrayOutputStream().also { CollectionSheetPdf.write(snapshot, it, receipts = if (includeReceipts) snapshot.invoices.flatMap { invoice -> invoice.payments.flatMap { payment -> receiptStore.list(payment.id).map { file -> (invoice.customer.name + " — " + invoice.number + " — " + payment.reference) to file } } } else emptyList()) }.toByteArray()
                requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
            }.onSuccess { notice = "تم تصدير PDF" }.onFailure { notice = "تعذر تصدير PDF، راجع طول البيانات" }
        }
        exportSheet = null
    }
    var section by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(if(defaultAgent.isBlank() || defaultCode.isBlank()) 8 else 3) }
    var historyCustomer by remember { mutableStateOf<Customer?>(null) }
    BackHandler(enabled=section!=3 || cloudBusy) {
        if(!cloudBusy) { if(section==4&&historyCustomer!=null){historyCustomer=null;section=4}else section=if(section in listOf(2,6,8))5 else 3 }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        CompactCashHeader(agent, toggleAppearance)
        key(section) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).wrapContentWidth(Alignment.CenterHorizontally).widthIn(max=760.dp).fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if(section == 3) {
            PageHeading("الرئيسية","كشف توريد النقدية")
            SectionTitle("ملخص الكشف الحالي")
            SummaryTiles("إجمالي الفواتير" to sheet.total.toPlainString(),"إجمالي السداد" to sheet.paid.toPlainString(),"المتبقي" to sheet.remaining.toPlainString(),"عدد الفواتير" to invoices.size.toString())
            if(invoices.isNotEmpty() || customer.isNotBlank() || number.isNotBlank() || amount.isNotBlank() || paid.isNotBlank() || notes.isNotBlank() || reference.isNotBlank()) FormGroup("الكشف قيد العمل") {
                DetailLine("رقم الكشف",sheetNumber.ifBlank { "غير محدد" })
                DetailLine("التاريخ",date.toString())
                Button(onClick={section=0},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("استكمال الكشف")}
            }
            SectionTitle("إجراءات سريعة")
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                ActionTile("تسجيل تحصيل",R.drawable.ht_add,Modifier.weight(1f),true){section=0}
                ActionTile("الكشوف",R.drawable.nav_records,Modifier.weight(1f)){section=1}
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                ActionTile("العملاء",R.drawable.ht_people,Modifier.weight(1f)){historyCustomer=null;section=4}
                ActionTile("التقارير",R.drawable.nav_reports,Modifier.weight(1f)){section=7}
            }
        }
        if(section == 4) {
            val selected=historyCustomer
            if(selected!=null){
                PageHeading(selected.name,"سجل العميل في الكشوف المحفوظة")
                val read=remember(savedIds,selected.id){runCatching{savedIds.map{store.read(it)}}}
                if(read.isFailure) Text("تعذر قراءة بعض الكشوف؛ لا يمكن عرض إجمالي موثوق.",color=MaterialTheme.colorScheme.error)
                else {
                    val rows=read.getOrThrow().flatMap{saved->saved.invoices.filter{it.customer.id==selected.id}.map{saved to it}}.sortedByDescending{it.first.date}
                    val total=rows.fold(BigDecimal.ZERO){a,r->a+r.second.amount}
                    val collected=rows.fold(BigDecimal.ZERO){a,r->a+r.second.paid}
                    SummaryTiles("قيمة الفواتير" to total.toPlainString(),"السداد" to collected.toPlainString(),"المتبقي" to (total-collected).toPlainString(),"الفواتير" to rows.size.toString())
                    rows.forEach{(saved,inv)->FormGroup("فاتورة "+inv.number){DetailLine("الكشف",saved.number);DetailLine("التاريخ",saved.date.toString());DetailLine("السداد",inv.paid.toPlainString());DetailLine("الحالة",inv.statusArabic)}}
                    if(rows.isEmpty()) Text("لا توجد فواتير محفوظة لهذا العميل")
                }
                Button(onClick={if(customer.isNotBlank() && customer!=selected.name && (number.isNotBlank()||amount.isNotBlank()||paid.isNotBlank()||notes.isNotBlank()||reference.isNotBlank())) { notice="أكمل الفاتورة الحالية أولاً" } else { customer=selected.name;historyCustomer=null;section=0 }},modifier=Modifier.fillMaxWidth()){Text("إضافة فاتورة للعميل")}
                TextButton(onClick={historyCustomer=null}){Text("رجوع")}
            }else{
                PageHeading("العملاء","دليل العملاء")
                var query by remember { mutableStateOf("") }
                OutlinedTextField(query,{query=it},placeholder={Text("بحث عن عميل")},modifier=Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(16.dp),leadingIcon={Icon(painterResource(R.drawable.ht_search),null)})
                val matches=if(query.isBlank())customers else CatalogSearch.matches(customers,query)
                SectionTitle("العملاء ("+matches.size+")")
                if(matches.isEmpty()) FormGroup("لا يوجد عملاء مطابقون"){Text("يمكن إضافة عميل عند تسجيل فاتورة.")}
                matches.forEach{item->key(item.id){
                    Card(onClick={historyCustomer=item},modifier=Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
                        Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            CashIconTile(R.drawable.ht_people)
                            Column(Modifier.weight(1f)){Text(item.name,style=MaterialTheme.typography.titleMedium);if(item.code.isNotBlank())Text(item.code,style=MaterialTheme.typography.bodySmall)}
                            Text("‹")
                        }
                    }
                }}
            }
        }
        if(section == 5) {
            SectionTitle("الإعدادات")
            SettingsGroup("الملف التعريفي"){
                SettingsRow("بيانات المندوب",R.drawable.ht_person){section=8}
            }
            SettingsGroup("الإدارة"){
                SettingsRow("العملاء",R.drawable.ht_people){historyCustomer=null;section=4}
                CashDivider()
                SettingsRow("كشوف التوريد",R.drawable.nav_records){section=1}
            }
            SettingsGroup("التخزين"){
                SettingsRow("النسخ الاحتياطي والاستعادة و Google Drive",R.drawable.ht_storage){section=2}
            }
            SettingsGroup("التطبيق"){
                SettingsRow("المظهر الفاتح والداكن",R.drawable.nav_settings){toggleAppearance()}
                CashDivider()
                SettingsRow("حول التطبيق",R.drawable.ht_info){section=6}
            }
        }
        if(section == 8){
            var profileName by remember { mutableStateOf(defaultAgent) }
            var profileCode by remember { mutableStateOf(defaultCode) }
            PageHeading("بيانات المندوب","تُستخدم تلقائيًا عند فتح كشف جديد")
            FormGroup("الملف التعريفي"){
                OutlinedTextField(profileName,{profileName=it},label={Text("اسم المندوب")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                OutlinedTextField(profileCode,{profileCode=it},label={Text("كود المندوب")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                Text("لن يؤدي تغيير المندوب الافتراضي إلى تعديل أي كشف محفوظ.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(enabled=profileName.isNotBlank()&&profileCode.isNotBlank(),onClick={
                runCatching {
                    val name=profileName.trim()
                    val value=profileCode.trim()
                    require(agentPrefs.edit().putString("name",name).putString("code",value).commit())
                    defaultAgent=name;defaultCode=value
                    if(invoices.isEmpty()&&sheetNumber.isBlank()&&customer.isBlank()&&number.isBlank()&&amount.isBlank()&&paid.isBlank()&&notes.isBlank()&&reference.isBlank()){
                        agent=name;code=value
                    }
                }.onSuccess { notice="تم حفظ بيانات المندوب الافتراضي";section=5 }
                 .onFailure { notice="تعذر حفظ بيانات المندوب" }
            },modifier=Modifier.fillMaxWidth()){Text("حفظ بيانات المندوب")}
        }
        if(section == 6) {
            CashAboutScreen()
        }
        if(section == 7){
            CashReports(savedIds,store)
        }
        if(section == 0) {
        PageHeading("كشف توريد نقدية","إضافة الفواتير والمدفوعات")
        SummaryTiles("إجمالي الفواتير" to sheet.total.toPlainString(),"السداد" to sheet.paid.toPlainString(),"المتبقي" to sheet.remaining.toPlainString(),"الفواتير" to invoices.size.toString())
        FormGroup("بيانات كشف التوريد") {
        OutlinedTextField(agent, { agent = it }, label = { Text("اسم المندوب") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(code, { code = it }, label = { Text("كود المندوب") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(sheetNumber, { sheetNumber = it }, label = { Text("رقم الكشف") }, modifier = Modifier.fillMaxWidth())
        DateField("التاريخ",date.toString(),{date=LocalDate.parse(it)},true)
        }
        FormGroup("إضافة فاتورة وتحصيل") {
        SmartCashCustomerField(customers, customer, { customer = it }, onAdd = { name ->
            runCatching { customerStore.add(name) }.onSuccess { saved ->
                customers = customerStore.read()
                customer = saved.name
            }.onFailure { error = "تعذر إضافة العميل، راجع الاسم" }.getOrNull()
        })
        OutlinedTextField(number, { number = it }, label = { Text("رقم الفاتورة") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(amount, { amount = it }, label = { Text("قيمة الفاتورة") }, modifier = Modifier.weight(1f), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal), singleLine = true)
        OutlinedTextField(paid, { paid = it }, label = { Text("السداد") }, modifier = Modifier.weight(1f), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal), singleLine = true)
        }
        Text("طريقة السداد", style = MaterialTheme.typography.labelLarge)
        Row {
            PaymentMethod.entries.forEach { m ->
                FilterChip(selected = method == m, onClick = { method = m }, label = { Text(when(m) {
                    PaymentMethod.CASH -> "نقدي"
                    PaymentMethod.FAWRY -> "فوري"
                    PaymentMethod.OTHER -> "أخرى"
                }) })
            }
        }
        if (method != PaymentMethod.CASH) OutlinedTextField(reference, { reference = it }, label = { Text("رقم عملية السداد") },modifier=Modifier.fillMaxWidth())
        OutlinedTextField(notes,{notes=it},label={Text("الملاحظات")},modifier=Modifier.fillMaxWidth(),minLines=2)
        Button(onClick = {
            runCatching {
                val value = amount.toBigDecimal()
                val payment = if (paid.isBlank()) BigDecimal.ZERO else paid.toBigDecimal()
                require(payment.signum() >= 0)
                val invoice = Invoice(customer = Customer(name = customer.trim()), number = number.trim(), amount = value,
                    payments = if (payment.signum() == 0) emptyList() else listOf(Payment(amount = payment, method = method, reference = if(method==PaymentMethod.CASH) "" else reference.trim())), notes=notes.trim())
                require(invoices.none { CatalogSearch.normalize(it.customer.name) == CatalogSearch.normalize(invoice.customer.name) && it.number == invoice.number })
                val savedCustomer = customerStore.add(invoice.customer.name)
                customers = customerStore.read()
                invoices.add(invoice.copy(customer = savedCustomer))
            }.onSuccess { customer = ""; number = ""; amount = ""; paid = ""; reference = ""; notes = ""; error = "" }
                .onFailure { error = "راجع البيانات وتأكد من عدم تكرار الفاتورة" }
        }, modifier = Modifier.fillMaxWidth()) { Text("إضافة فاتورة") }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
        Text("الفواتير المسجلة (" + invoices.size + ")", style = MaterialTheme.typography.titleMedium)
        if (invoices.isEmpty()) Text("لم تتم إضافة فواتير إلى الكشف بعد", style = MaterialTheme.typography.bodyMedium)
        invoices.forEach { invoice -> key(invoice.id) {
            FormGroup(invoice.customer.name + " — " + invoice.number) {
                    DetailLine("قيمة الفاتورة",invoice.amount.toPlainString())
                    DetailLine("السداد",invoice.paid.toPlainString())
                    DetailLine("الحالة",invoice.statusArabic)
                    if(invoice.notes.isNotBlank())DetailLine("الملاحظات",invoice.notes)
                    CashDivider()
                    invoice.payments.forEach { p -> Text(p.amount.toPlainString() + " — " + when(p.method) { PaymentMethod.CASH -> "نقدي"; PaymentMethod.FAWRY -> "فوري"; PaymentMethod.OTHER -> "أخرى" } + " " + p.reference) }
                    invoice.payments.forEach { p -> Row { TextButton(onClick = { editPayment = invoice.id to p }) { Text("تعديل دفعة " + p.amount.toPlainString()) }; TextButton(onClick = { pendingDelete = invoice.id to p.id }) { Text("حذف الدفعة") } } }
                    TextButton(onClick = { editInvoice = invoice }) { Text("تعديل الفاتورة") }
                    TextButton(onClick = { additionalPayment = invoice.id }) { Text("إضافة دفعة سداد") }
                    invoice.payments.filter { it.method == PaymentMethod.FAWRY }.forEach { payment ->
                        val receipts = remember(payment.id, receiptRevision) { receiptStore.list(payment.id) }
                        Text("إيصالات فوري: " + receipts.size)
                        receipts.forEachIndexed { index, file -> TextButton(onClick = { previewFile = file }) { Text("معاينة إيصال " + (index+1)) } }
                        TextButton(onClick = {
                            runCatching { store.save(sheet) }.onSuccess {
                                savedIds = store.ids()
                                receiptPayment = payment.id
                                pickReceipt.launch(arrayOf("image/jpeg","image/png","image/webp","application/pdf"))
                            }.onFailure { notice = "تعذر حفظ الكشف قبل إرفاق الإيصال" }
                        }) { Text("إرفاق إيصال فوري") }
                        TextButton(onClick = {
                            runCatching {
                                store.save(sheet)
                                draftStore.save(draft)
                                val dir = File(context.cacheDir,"receipt-camera").apply { mkdirs() }
                                val file = File.createTempFile("capture-", ".jpg",dir)
                                cameraPath = file.absolutePath
                                receiptPayment = payment.id
                                camera.launch(androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".receipts",file))
                            }.onFailure {
                                cameraPath?.let { File(it).delete() }
                                cameraPath = null; receiptPayment = null
                                notice = "تعذر فتح الكاميرا"
                            }
                        }) { Text("تصوير الإيصال") }
                    }
                    TextButton(onClick = { pendingDelete = invoice.id to null }) { Text("حذف") }
                }
            }
        }
        FormGroup("الإجماليات"){
            DetailLine("إجمالي الفواتير",sheet.total.toPlainString())
            DetailLine("إجمالي السداد",sheet.paid.toPlainString())
            DetailLine("المتبقي",sheet.remaining.toPlainString())
        }
        Button(onClick = {
            runCatching { require(agent.isNotBlank() && code.isNotBlank()); store.save(sheet) }
                .onSuccess { savedIds = store.ids(); notice = "تم حفظ الكشف" }
                .onFailure { notice = "تعذر الحفظ، راجع البيانات" }
        },modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)) { Text("حفظ الكشف") }
        FormGroup("كشف التوريد والطباعة"){
        Row(verticalAlignment=Alignment.CenterVertically) { Checkbox(checked = includeReceipts, onCheckedChange = { includeReceipts = it }); Text("إضافة الإيصالات إلى ملف PDF") }
        OutlinedButton(onClick = {
            exportSheet = sheet
            export.launch("CashTracker-" + sheet.date + ".pdf")
        }, enabled = invoices.isNotEmpty() && agent.isNotBlank() && code.isNotBlank(),modifier=Modifier.fillMaxWidth()) { Text("تصدير كشف A4") }
        OutlinedButton(onClick = {
            runCatching {
                val attachments = if (includeReceipts) sheet.invoices.flatMap { invoice ->
                    invoice.payments.flatMap { payment ->
                        receiptStore.list(payment.id).map { file -> (invoice.customer.name + " — " + invoice.number + " — " + payment.reference) to file }
                    }
                } else emptyList()
                CollectionPrint.start(context,sheet,attachments)
            }.onFailure { notice = "تعذر تجهيز الكشف للطباعة" }
        }, enabled = invoices.isNotEmpty() && agent.isNotBlank() && code.isNotBlank(),modifier=Modifier.fillMaxWidth()) { Text("طباعة الكشف مباشرة") }
        }
        }
        if(section == 1) {
        PageHeading("الكشوف المحفوظة","سجل كشوف التوريد")
        OutlinedButton(onClick = {
            if(customer.isNotBlank()||number.isNotBlank()||amount.isNotBlank()||paid.isNotBlank()||notes.isNotBlank()||reference.isNotBlank()){notice="أكمل الفاتورة الحالية أولاً";return@OutlinedButton}
            runCatching { if(invoices.isNotEmpty()||sheetNumber.isNotBlank())store.save(sheet) }.onSuccess {
                savedIds = store.ids(); sheetId = UUID.randomUUID().toString(); sheetNumber = ""; date = LocalDate.now(); agent = defaultAgent; code = defaultCode
                invoices.clear(); customer = ""; number = ""; amount = ""; paid = ""; reference = ""; notes = ""
                notice = "تم حفظ الكشف السابق وفتح كشف جديد"; section = 0
            }.onFailure { notice = "تعذر حفظ الكشف السابق" }
        }) { Text("حفظ وفتح كشف جديد") }
        }
        if(section == 2) {
        Text("النسخ الاحتياطي والاستعادة",style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(backupPassword,{ backupPassword = it },label = { Text("كلمة مرور النسخة الاحتياطية") },visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),singleLine = true)
        OutlinedButton(enabled = backupPassword.length >= 8,onClick = { backup.launch("CashTracker-backup-" + LocalDate.now() + ".ctbackup") }) { Text("تصدير نسخة احتياطية") }
        OutlinedButton(enabled = backupPassword.length >= 8,onClick = { restoreBackup.launch(arrayOf("*/*")) }) { Text("استعادة نسخة احتياطية") }
        HorizontalDivider()
        Text("Google Drive", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(enabled = !cloudBusy && backupPassword.length >= 8, onClick = { startCloud(false) }) { Text("رفع نسخة مشفرة إلى Google Drive") }
        OutlinedButton(enabled = !cloudBusy && backupPassword.length >= 8, onClick = { startCloud(true) }) { Text("استعادة أحدث نسخة من Google Drive") }
        if (cloudBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("احتفظ بكلمة المرور؛ لا يمكن استعادة النسخة المشفرة بدونها (8 أحرف على الأقل)")
        }
        if(section == 1) {
        var sheetQuery by remember { mutableStateOf("") }
        OutlinedTextField(sheetQuery, { sheetQuery = it }, label = { Text("بحث برقم الكشف أو التاريخ أو المندوب") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        if (savedIds.isEmpty()) Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp)) { Text("لا توجد كشوف محفوظة", style = MaterialTheme.typography.titleMedium); Text("سجل التحصيل واحفظ الكشف ليظهر هنا.") } }
        val reads=remember(savedIds){savedIds.map{it to runCatching{store.read(it)}}}
        if(reads.any{it.second.isFailure})Text("تعذر قراءة بعض الكشوف",color=MaterialTheme.colorScheme.error)
        val visible=reads.mapNotNull{(id,result)->result.getOrNull()?.let{id to it}}.filter{(_,saved)->sheetQuery.isBlank()||(saved.number+" "+saved.date+" "+saved.agentName).contains(sheetQuery.trim(),ignoreCase=true)}.sortedByDescending{it.second.date}
        if(visible.isEmpty()&&savedIds.isNotEmpty())Text("لا توجد نتائج")
        visible.forEach { (id,saved) ->
            Card(modifier = Modifier.fillMaxWidth(), colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface), onClick = {
                if(customer.isNotBlank()||number.isNotBlank()||amount.isNotBlank()||paid.isNotBlank()||notes.isNotBlank()||reference.isNotBlank()){notice="أكمل الفاتورة الحالية قبل فتح كشف آخر";return@Card}
                runCatching { if(invoices.isNotEmpty()||sheetNumber.isNotBlank())store.save(sheet); store.read(id) }.onSuccess { old ->
                    sheetId = old.id; sheetNumber = old.number; date = old.date
                    agent = old.agentName; code = old.agentCode
                    invoices.clear(); invoices.addAll(old.invoices); customer = ""; number = ""; amount = ""; paid = ""; reference = ""; notes = ""; notice = "تم فتح الكشف"; section = 0
                }.onFailure { notice = "تعذر قراءة الكشف" }
            }) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("كشف رقم " + saved.number.ifBlank { "—" }, style = MaterialTheme.typography.titleMedium)
                Text(saved.date.toString() + " • " + saved.agentName, style = MaterialTheme.typography.bodySmall)
                Text("السداد: " + saved.paid.toPlainString() + " ج.م", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
                Text("الفواتير: " + saved.invoices.size + " | المتبقي: " + saved.remaining.toPlainString())
            } }
        }
        Text("احفظ التعديلات قبل فتح كشف آخر")
        }
        if(notice.isNotBlank()) Text(notice)
        }
        }
        if(section in listOf(3,1,7,5)){
            NavigationBar(containerColor=MaterialTheme.colorScheme.surface,tonalElevation=0.dp) {
                listOf(Triple(3,R.drawable.nav_home,"الرئيسية"),Triple(1,R.drawable.nav_records,"الكشوف"),Triple(7,R.drawable.nav_reports,"التقارير"),Triple(5,R.drawable.nav_settings,"الإعدادات")).forEach{(id,asset,label)->
                    NavigationBarItem(selected=section==id,onClick={section=id},enabled=!cloudBusy,
                        colors=NavigationBarItemDefaults.colors(selectedIconColor=MaterialTheme.colorScheme.primary,selectedTextColor=MaterialTheme.colorScheme.primary,indicatorColor=MaterialTheme.colorScheme.primaryContainer,unselectedIconColor=MaterialTheme.colorScheme.onSurfaceVariant,unselectedTextColor=MaterialTheme.colorScheme.onSurfaceVariant),
                        icon={Icon(painterResource(asset),null,Modifier.size(24.dp))},label={Text(label,maxLines=1,style=MaterialTheme.typography.labelSmall)})
                }
            }
        }else if(!cloudBusy){
            TextButton(onClick={if(section==4&&historyCustomer!=null)historyCustomer=null else section=if(section in listOf(2,6,8))5 else 3},modifier=Modifier.fillMaxWidth()){Text("رجوع")}
        }
    }
}


/**
 * Adapted from HatchTracker's SmartCatalogField: the menu does not take
 * keyboard focus; the arrow reveals the saved directory with an empty query.
 * Explicit selection restores the saved customer name; CustomerStore retains
 * the original customer's ID/code and prevents normalized duplicate names.
 */
@Composable
private fun SmartCashCustomerField(
    customers: List<Customer>,
    query: String,
    change: (String) -> Unit,
    onAdd: (String) -> Customer?
) {
    var open by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf(false) }
    var fieldWidth by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val normalized = CatalogSearch.normalize(query)
    val exact = customers.firstOrNull { CatalogSearch.normalize(it.name) == normalized }
    val matches = remember(customers, query, all) {
        val term = if (all) "" else query.trim()
        val names = CatalogSearch.matches(customers, term)
        val codes = if (term.isBlank()) emptyList() else customers.filter {
            it.code.isNotBlank() && it.code.contains(term, ignoreCase = true)
        }.sortedBy { if (it.code.equals(term, ignoreCase = true)) 0 else 1 }
        (codes + names).distinctBy { it.id }
    }
    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = query,
            onValueChange = { value -> change(value); all = false; open = true },
            label = { Text("العميل *") },
            placeholder = { Text("اكتب الاسم أو الكود أو اختر") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().onSizeChanged { fieldWidth = it.width }
                .onFocusChanged { focus ->
                    if (!focus.isFocused) open = false
                    else if (query.isBlank()) { all = true; open = true }
                },
            shape = RoundedCornerShape(14.dp),
            trailingIcon = {
                IconButton(onClick = { if (open && all) open = false else { all = true; open = true } }) {
                    Text(if (open) "▴" else "▾", color = MaterialTheme.colorScheme.primary)
                }
            }
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            properties = PopupProperties(focusable = false),
            modifier = Modifier.then(if (fieldWidth > 0) Modifier.width(with(density) { fieldWidth.toDp() }) else Modifier)
                .heightIn(max = 300.dp)
        ) {
            matches.take(100).forEach { match ->
                DropdownMenuItem(
                    text = { Column {
                        Text(match.name, style = MaterialTheme.typography.bodyMedium)
                        if (match.code.isNotBlank()) Text("الكود: " + match.code, style = MaterialTheme.typography.labelSmall)
                    } },
                    onClick = { change(match.name); open = false; all = false }
                )
            }
            if (matches.size > 100) DropdownMenuItem(text = { Text("اكتب اسمًا أو كودًا لتضييق النتائج") }, onClick = { open = false })
            if (!all && normalized.isNotEmpty() && exact == null && customers.none { it.code.isNotBlank() && it.code.equals(query.trim(), ignoreCase = true) }) {
                DropdownMenuItem(
                    text = { Text("إضافة «" + query.trim() + "»", color = MaterialTheme.colorScheme.primary) },
                    onClick = { onAdd(query.trim())?.let { change(it.name); open = false; all = false } }
                )
            }
            if (matches.isEmpty() && (all || normalized.isEmpty())) {
                DropdownMenuItem(text = { Text("اكتب اسم العميل للإضافة") }, onClick = { open = false })
            }
        }
    }
}


/** CashTracker-specific version of the shared HatchTracker About screen. */
@Composable
private fun CashAboutScreen() {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.25f
    val version = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName,0).versionName.orEmpty() }.getOrDefault("")
    }
    var privacy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.ct_mark),"CashTracker",Modifier.size(104.dp),contentScale=ContentScale.Fit)
        Text("CashTracker",style=MaterialTheme.typography.headlineMedium,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold)
        Text("إدارة التحصيل وكشوف التوريد",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
    FormGroup("معلومات التطبيق") {
        DetailLine("الإصدار",version.ifBlank { "—" })
        Text("مساعد المندوب لتسجيل العملاء والفواتير والمدفوعات، ومتابعة الأرصدة وتجهيز كشوف توريد النقدية للطباعة.")
    }
    FormGroup("الخصوصية والدعم") {
        SettingsRow("سياسة الخصوصية",R.drawable.ht_info){privacy=true}
        CashDivider()
        DetailLine("الدعم الفني","AppCore.web@gmail.com")
    }
    FormGroup("التطوير") {
        Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
            Text("Developed by K.A",style=MaterialTheme.typography.titleMedium)
            Image(painterResource(if(dark) R.drawable.ka_dark else R.drawable.ka_light),"K.A",Modifier.fillMaxWidth().height(112.dp),contentScale=ContentScale.Fit)
        }
    }
    if(privacy) AlertDialog(
        onDismissRequest={privacy=false},
        title={Text("سياسة الخصوصية")},
        text={Column(Modifier.heightIn(max=440.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text("بيانات العمل",style=MaterialTheme.typography.titleSmall)
            Text("يحفظ التطبيق بيانات المندوب والعملاء والفواتير والمدفوعات والمرفقات في مساحة التطبيق على الجهاز. يمكنك العمل دون ربط Google Drive.")
            Text("النسخ الاحتياطي والاستعادة",style=MaterialTheme.typography.titleSmall)
            Text("يمكنك إنشاء نسخة احتياطية مشفرة بكلمة مرور تختارها، وحفظها على جهازك أو رفعها إلى Google Drive بموافقتك. احتفظ بكلمة المرور؛ تحتاج إليها للاستعادة.")
            Text("ملفات PDF والمشاركة",style=MaterialTheme.typography.titleSmall)
            Text("راجع بيانات الكشف والإيصالات قبل تصديرها أو طباعتها أو مشاركتها. احتفظ بالملفات في مكان خاص، لأن الملفات المصدرة ليست بالضرورة مشفرة.")
            Text("الدعم",style=MaterialTheme.typography.titleSmall)
            Text("للاستفسار عن التطبيق أو الخصوصية: AppCore.web@gmail.com")
        }},
        confirmButton={TextButton(onClick={privacy=false}){Text("إغلاق")}}
    )
}
