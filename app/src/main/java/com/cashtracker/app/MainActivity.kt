package com.cashtracker.app

import android.os.Bundle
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
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF008A55), secondary = Color(0xFF082C50), primaryContainer = Color(0xFFDCF5E8), onPrimaryContainer = Color(0xFF082C50), secondaryContainer = Color(0xFFE1EBF3), tertiary = Color(0xFF006B50), background = Color(0xFFF5F7FA), surface = Color.White, surfaceVariant = Color(0xFFE8EDF1), onSurface = Color(0xFF102B42))) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { CollectionEditor() }
            }
        }
    }
}

@Composable
private fun CollectionEditor() {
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
    var agent by remember { mutableStateOf(initial?.sheet?.agentName ?: "") }
    var code by remember { mutableStateOf(initial?.sheet?.agentCode ?: "") }
    var customer by remember { mutableStateOf(initial?.customer ?: "") }
    var number by remember { mutableStateOf(initial?.invoice ?: "") }
    var amount by remember { mutableStateOf(initial?.amount ?: "") }
    var method by remember { mutableStateOf(initial?.method?.let { runCatching { PaymentMethod.valueOf(it) }.getOrNull() } ?: PaymentMethod.CASH) }
    var reference by remember { mutableStateOf(initial?.reference ?: "") }
    var paid by remember { mutableStateOf(initial?.paid ?: "") }
    var error by remember { mutableStateOf("") }
    val invoices = remember { mutableStateListOf<Invoice>().apply { addAll(initial?.sheet?.invoices.orEmpty()) } }
    val sheet = CollectionSheet(id = sheetId, number = sheetNumber, agentCode = code, agentName = agent, date = date, invoices = invoices.toList())
    val draft = CollectionDraft(sheet,customer,number,amount,paid,method.name,reference)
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
    var includeReceipts by remember { mutableStateOf(true) }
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
    var section by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(3) }
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Surface(color = MaterialTheme.colorScheme.secondary) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Surface(color = Color.White, shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)) { Image(androidx.compose.ui.res.painterResource(R.drawable.ct_mark), contentDescription = "CashTracker", modifier = Modifier.size(48.dp)) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("CashTracker", color = Color.White, style = MaterialTheme.typography.titleLarge)
                    Text("إدارة التحصيل والمبيعات", color = Color(0xFFDCE9F3), style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = { section = 5 }, enabled = !cloudBusy) { Text("الإعدادات", color = Color.White) }
            }
        }
        key(section) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if(section == 3) {
            Text("نظرة عامة", style = MaterialTheme.typography.headlineSmall)
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondary, contentColor = Color.White)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("تحصيل الكشف الحالي")
                    Text(sheet.paid.toPlainString() + " ج.م", style = MaterialTheme.typography.headlineLarge)
                    Text("الفواتير: " + invoices.size + "   |   المتبقي: " + sheet.remaining.toPlainString())
                }
            }
            Button(onClick = { section = 0 }, modifier = Modifier.fillMaxWidth()) { Text("تسجيل تحصيل") }
            OutlinedButton(onClick = { section = 1 }, modifier = Modifier.fillMaxWidth()) { Text("الكشوف المحفوظة (" + savedIds.size + ")") }
            OutlinedButton(onClick = { section = 4 }, modifier = Modifier.fillMaxWidth()) { Text("العملاء (" + customers.size + ")") }
            OutlinedButton(onClick = { section = 2 }, modifier = Modifier.fillMaxWidth()) { Text("النسخ الاحتياطي و Google Drive") }
        }
        if(section == 4) {
            Text("العملاء", style = MaterialTheme.typography.headlineSmall)
            var query by remember { mutableStateOf("") }
            OutlinedTextField(query, { query = it }, label = { Text("بحث عن عميل") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            val matches = if (query.isBlank()) customers else CatalogSearch.matches(customers, query)
            if (matches.isEmpty()) Text("لا يوجد عملاء مطابقون")
            matches.forEach { item ->
                ElevatedCard(onClick = { customer = item.name; section = 0 }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) { Text(item.name); if(item.code.isNotBlank()) Text(item.code) }
                }
            }
        }
        if(section == 5) {
            Text("الإعدادات", style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(agent, { agent = it }, label = { Text("اسم المندوب") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(code, { code = it }, label = { Text("كود المندوب") }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { section = 2 }, modifier = Modifier.fillMaxWidth()) { Text("التخزين والنسخ الاحتياطي") }
            OutlinedButton(onClick = { section = 6 }, modifier = Modifier.fillMaxWidth()) { Text("حول التطبيق") }
        }
        if(section == 6) {
            Text("CashTracker", style = MaterialTheme.typography.headlineLarge)
            Text("إدارة التحصيل والمبيعات")
            Text("الإصدار " + (context.packageManager.getPackageInfo(context.packageName,0).versionName ?: ""))
            Text("تطبيق مستقل لإدارة كشوف التحصيل والفواتير والإيصالات.")
        }
        if(section == 0) {
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.padding(16.dp)) {
                Text("إجمالي التحصيل",style = MaterialTheme.typography.labelLarge)
                Text(sheet.paid.toPlainString() + " ج.م",style = MaterialTheme.typography.headlineMedium)
                Text("الفواتير: " + invoices.size + "  |  المتبقي: " + sheet.remaining.toPlainString())
            }
        }
        ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("بيانات كشف التحصيل",style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(agent, { agent = it }, label = { Text("اسم المندوب") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(code, { code = it }, label = { Text("كود المندوب") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(sheetNumber, { sheetNumber = it }, label = { Text("رقم الكشف") }, modifier = Modifier.fillMaxWidth())
        Text("التاريخ: " + sheet.date.toString(), style = MaterialTheme.typography.bodyMedium)
        }
        }
        ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("إضافة فاتورة وتحصيل", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(customer, { customer = it }, label = { Text("اسم العميل") }, modifier = Modifier.fillMaxWidth())
        if (customer.isNotBlank()) {
            CatalogSearch.matches(customers, customer).filter { it.name != customer }.take(5).forEach { match ->
                TextButton(onClick = { customer = match.name }) { Text(match.name) }
            }
        }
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
        if (method != PaymentMethod.CASH) OutlinedTextField(reference, { reference = it }, label = { Text("رقم عملية السداد") })
        Button(onClick = {
            runCatching {
                val value = amount.toBigDecimal()
                val payment = if (paid.isBlank()) BigDecimal.ZERO else paid.toBigDecimal()
                require(payment.signum() >= 0)
                val invoice = Invoice(customer = Customer(name = customer.trim()), number = number.trim(), amount = value,
                    payments = if (payment.signum() == 0) emptyList() else listOf(Payment(amount = payment, method = method, reference = reference.trim())))
                require(invoices.none { CatalogSearch.normalize(it.customer.name) == CatalogSearch.normalize(invoice.customer.name) && it.number == invoice.number })
                val savedCustomer = customerStore.add(invoice.customer.name)
                customers = customerStore.read()
                invoices.add(invoice.copy(customer = savedCustomer))
            }.onSuccess { customer = ""; number = ""; amount = ""; paid = ""; reference = ""; error = "" }
                .onFailure { error = "راجع البيانات وتأكد من عدم تكرار الفاتورة" }
        }, modifier = Modifier.fillMaxWidth()) { Text("إضافة فاتورة") }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
        }
        Text("الفواتير المسجلة (" + invoices.size + ")", style = MaterialTheme.typography.titleMedium)
        if (invoices.isEmpty()) Text("لم تتم إضافة فواتير إلى الكشف بعد", style = MaterialTheme.typography.bodyMedium)
        invoices.forEach { invoice ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(invoice.customer.name + " — " + invoice.number)
                    Text("القيمة: " + invoice.amount.toPlainString() + " | السداد: " + invoice.paid.toPlainString())
                    Text(invoice.statusArabic)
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
        HorizontalDivider()
        Text("إجمالي الفواتير: " + sheet.total.toPlainString())
        Text("إجمالي السداد: " + sheet.paid.toPlainString())
        Text("المتبقي: " + sheet.remaining.toPlainString())
        Button(onClick = {
            runCatching { require(agent.isNotBlank() && code.isNotBlank()); store.save(sheet) }
                .onSuccess { savedIds = store.ids(); notice = "تم حفظ الكشف" }
                .onFailure { notice = "تعذر الحفظ، راجع البيانات" }
        }) { Text("حفظ الكشف") }
        Row { Checkbox(checked = includeReceipts, onCheckedChange = { includeReceipts = it }); Text("إضافة الإيصالات إلى ملف PDF") }
        OutlinedButton(onClick = {
            exportSheet = sheet
            export.launch("CashTracker-" + sheet.date + ".pdf")
        }, enabled = invoices.isNotEmpty() && agent.isNotBlank() && code.isNotBlank()) { Text("تصدير كشف A4") }
        OutlinedButton(onClick = {
            runCatching {
                val attachments = if (includeReceipts) sheet.invoices.flatMap { invoice ->
                    invoice.payments.flatMap { payment ->
                        receiptStore.list(payment.id).map { file -> (invoice.customer.name + " — " + invoice.number + " — " + payment.reference) to file }
                    }
                } else emptyList()
                CollectionPrint.start(context,sheet,attachments)
            }.onFailure { notice = "تعذر تجهيز الكشف للطباعة" }
        }, enabled = invoices.isNotEmpty() && agent.isNotBlank() && code.isNotBlank()) { Text("طباعة الكشف مباشرة") }
        }
        if(section == 1) {
        Text("الكشوف المحفوظة",style = MaterialTheme.typography.titleLarge)
        OutlinedButton(onClick = {
            runCatching { store.save(sheet) }.onSuccess {
                savedIds = store.ids(); sheetId = UUID.randomUUID().toString(); sheetNumber = ""; date = LocalDate.now()
                invoices.clear(); customer = ""; number = ""; amount = ""; paid = ""; reference = ""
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
        savedIds.forEach { id ->
            val saved = runCatching { store.read(id) }.getOrNull()
            if (saved != null && (sheetQuery.isBlank() || (saved.number + " " + saved.date + " " + saved.agentName).contains(sheetQuery.trim(), ignoreCase = true))) {
            ElevatedCard(modifier = Modifier.fillMaxWidth(), onClick = {
                runCatching { store.save(sheet); store.read(id) }.onSuccess { old ->
                    sheetId = old.id; sheetNumber = old.number; date = old.date
                    agent = old.agentName; code = old.agentCode
                    invoices.clear(); invoices.addAll(old.invoices); customer = ""; number = ""; amount = ""; paid = ""; reference = ""; notice = "تم فتح الكشف"; section = 0
                }.onFailure { notice = "تعذر قراءة الكشف" }
            }) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("كشف رقم " + saved.number.ifBlank { "—" }, style = MaterialTheme.typography.titleMedium)
                Text(saved.date.toString() + " • " + saved.agentName, style = MaterialTheme.typography.bodySmall)
                Text("السداد: " + saved.paid.toPlainString() + " ج.م", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
                Text("الفواتير: " + saved.invoices.size + " | المتبقي: " + saved.remaining.toPlainString())
            } }
            }
        }
        Text("احفظ التعديلات قبل فتح كشف آخر")
        }
        if(notice.isNotBlank()) Text(notice)
        }
        }
        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
            listOf(Triple(3,"⌂","الرئيسية"),Triple(0,"+","التحصيل"),Triple(1,"▤","الكشوف"),Triple(4,"●","العملاء"),Triple(5,"⚙","الإعدادات")).forEach { (id,symbol,label) ->
                NavigationBarItem(selected = section == id, onClick = { section = id }, enabled = !cloudBusy, icon = { Text(symbol, style = MaterialTheme.typography.titleLarge) }, label = { Text(label, style = MaterialTheme.typography.labelSmall) })
            }
        }
    }
}
