package com.cashtracker.app

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import java.util.UUID
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import com.cashtracker.app.domain.*
import java.math.BigDecimal
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableIntStateOf(0)
    private var isForeground by mutableStateOf(false)
    private var incoming by mutableStateOf<android.content.Intent?>(null)
    override fun onResume(){super.onResume();isForeground=true;resumeTick++}
    override fun onPause(){isForeground=false;super.onPause()}
    override fun onNewIntent(intent:android.content.Intent){super.onNewIntent(intent);setIntent(intent);incoming=intent}
    fun consumeNotice(){incoming=null}
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val setup=runCatching{CashVault.prepareLegacy(this);CashOnboardingPrefs.enterIfNeeded(this)}
        val needsWelcome=setup.getOrDefault(true)
        runCatching{CashSyncPrefs.schedule(this)}
        incoming=intent
        val animateLaunch = savedInstanceState == null &&
            intent?.action == android.content.Intent.ACTION_MAIN &&
            android.animation.ValueAnimator.areAnimatorsEnabled()
        setContent {
            var onboarding by remember { mutableStateOf(needsWelcome) }
            var vaultFailed by remember { mutableStateOf(setup.isFailure) }
            var identityRevision by remember { mutableIntStateOf(0) }
            var showSplash by remember { mutableStateOf(animateLaunch) }
            LaunchedEffect(incoming?.action) {
                if (incoming?.action != android.content.Intent.ACTION_MAIN) showSplash = false
            }
            LaunchedEffect(showSplash) {
                if (showSplash) {
                    kotlinx.coroutines.delay(780L)
                    showSplash = false
                }
            }
            val prefs = remember { getSharedPreferences("cashtracker_appearance", MODE_PRIVATE) }
            var dark by remember { mutableStateOf(prefs.getBoolean("dark", false)) }
            SideEffect {
                val style = if(dark && !showSplash) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT,android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle=style,navigationBarStyle=style)
            }
            MaterialTheme(colorScheme=cashColors(dark),typography=cashTypography(),shapes=Shapes(small=RoundedCornerShape(10.dp),medium=RoundedCornerShape(16.dp),large=RoundedCornerShape(22.dp))) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
                        val scope=rememberCoroutineScope()
                        val updateSession=remember { CashUpdateSession(this@MainActivity,scope) }
                        val accountKey=remember(resumeTick,identityRevision,onboarding){CashVault.currentKey(this@MainActivity)}
                        LaunchedEffect(resumeTick,identityRevision){
                            if(!onboarding){runCatching{CashOnboardingPrefs.enterIfNeeded(this@MainActivity)}.onSuccess{onboarding=it}.onFailure{vaultFailed=true}}
                        }
                        LaunchedEffect(resumeTick,onboarding){
                            // First-run setup owns the UI; do not interrupt it with a release dialog.
                            if(!onboarding&&accountKey!=null&&!vaultFailed){
                                CashUpdatePreferences.schedule(this@MainActivity)
                                AppCoreInstallation.refresh(this@MainActivity)
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){UpdateNoticeCenter.reconcileLive(applicationContext)}
                                if(incoming?.action!=UpdateNoticeCenter.OPEN)updateSession.check(false)
                            }
                        }
                        var licenseActive by remember(accountKey){mutableStateOf(false)}
                        var licenseRefresh by remember { mutableIntStateOf(0) }
                        LaunchedEffect(accountKey,onboarding,resumeTick,licenseRefresh,isForeground){
                            while(accountKey!=null&&!onboarding&&isForeground){
                                licenseActive=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){CashLicenseRuntime.active(this@MainActivity)}
                                kotlinx.coroutines.delay(1000L)
                            }
                        }
                        // Independent, low-frequency read-only status checks. Local expiration still
                        // closes protected operations even if the network request is slow or unavailable.
                        LaunchedEffect(accountKey,onboarding,licenseActive,isForeground,licenseRefresh){
                            var backoff=60000L
                            while(accountKey!=null&&!onboarding&&licenseActive&&isForeground){
                                val result=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){CashLicenseRuntime.pollStatus(this@MainActivity)}
                                if(result.confirmedDenial()){
                                    licenseActive=false
                                    CashSyncPrefs.pauseForAccountSwitch(this@MainActivity)
                                    break
                                }
                                if(result==com.cashtracker.app.licensing.LicenseStatusContract.Outcome.ACTIVE){
                                    backoff=60000L
                                    kotlinx.coroutines.delay(kotlin.random.Random.nextLong(300000L,600001L))
                                }else{
                                    kotlinx.coroutines.delay(backoff+kotlin.random.Random.nextLong(0L,15001L))
                                    backoff=(backoff*2).coerceAtMost(600000L)
                                }
                            }
                        }
                        val workspace=remember(accountKey,onboarding,licenseActive){
                            if(accountKey==null||onboarding||vaultFailed||!licenseActive)null else runCatching{
                                CashVault.open(this@MainActivity).also{CashSyncArchive.recover(it);PermanentDeletion.recover(it)}
                            }.getOrNull()
                        }
                        if (showSplash) {
                            CashLaunchSplash()
                            BackHandler { showSplash = false }
                        } else if(vaultFailed||(!onboarding&&accountKey!=null&&licenseActive&&workspace==null)){
                            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),contentAlignment=Alignment.Center){
                                Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                                    Text("تعذر فتح مساحة بيانات الحساب",style=MaterialTheme.typography.titleLarge)
                                    Text("بياناتك محفوظة. أعد المحاولة دون حذف التطبيق أو مسح البيانات.")
                                    Button(onClick={recreate()},modifier=Modifier.fillMaxWidth()){Text("إعادة المحاولة")}
                                }
                            }
                        } else if(onboarding || accountKey==null){
                            CashWelcome(this@MainActivity,isForeground){if(GoogleAccountSession.verifiedForAccess(this@MainActivity)){identityRevision++;onboarding=false}}
                        } else if(!licenseActive){
                            CashLicenseAccessScreen(this@MainActivity){licenseRefresh++;identityRevision++}
                            CashUpdateDialog(true,updateSession)
                        } else {
                            val activeWorkspace=requireNotNull(workspace)
                            key(activeWorkspace.ownerKey){
                                CompositionLocalProvider(LocalCashVault provides activeWorkspace){
                                    CollectionEditor(updateSession,incoming,{consumeNotice()},isForeground,{
                                        identityRevision++
                                        runCatching{CashOnboardingPrefs.enterIfNeeded(this@MainActivity)}.onSuccess{onboarding=it}.onFailure{vaultFailed=true}
                                    }) { dark = !dark; prefs.edit().putBoolean("dark",dark).apply() }
                                    CashUpdateDialog(true,updateSession)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A short, local vector animation; never waits for network or a timer on resume. */
@Composable
private fun CashLaunchSplash() {
    Surface(Modifier.fillMaxSize(),color=Color.White) {
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
            AndroidView(
                factory={ context ->
                    android.widget.ImageView(context).apply {
                        contentDescription="CashTracker"
                        scaleType=android.widget.ImageView.ScaleType.FIT_CENTER
                        setImageResource(R.drawable.ct_splash_animated)
                        post { (drawable as? android.graphics.drawable.Animatable)?.start() }
                    }
                },
                modifier=Modifier.size(288.dp)
            )
        }
    }
}

@Composable
private fun CollectionEditor(updateSession:CashUpdateSession,incoming:android.content.Intent?,consumeNotice:()->Unit,foreground:Boolean,onAccountChanged:()->Unit,toggleAppearance:()->Unit) {
    val context = LocalCashVault.current
    val activity = requireNotNull(androidx.activity.compose.LocalActivity.current as? ComponentActivity)
    val finishInput=cashFinishInput()
    val store = remember(context) { CollectionStore(context) }
    val customerStore = remember(context) { CustomerStore(context) }
    var customers by remember { mutableStateOf(runCatching { customerStore.read() }.getOrDefault(emptyList())) }
    val draftStore = remember(context) { DraftStore(context) }
    val restored = remember { runCatching { draftStore.read() } }
    val initial = restored.getOrNull()
    val initialSaved=remember(initial?.sheet?.id){initial?.sheet?.id?.let{runCatching{store.read(it)}.getOrNull()}}
    var sheetId by remember { mutableStateOf(initial?.sheet?.id ?: UUID.randomUUID().toString()) }
    var sheetNumber by remember { mutableStateOf(initialSaved?.number?.takeIf{it.isNotBlank()} ?: initial?.sheet?.number?.takeIf{it.isNotBlank()} ?: runCatching{store.nextNumber()}.getOrDefault("")) }
    var date by remember { mutableStateOf(if(initial?.sheet?.number.isNullOrBlank())initialSaved?.date ?: initial?.sheet?.date ?: LocalDate.now() else initial?.sheet?.date ?: LocalDate.now()) }
    var savedIds by remember { mutableStateOf(store.ids()) }
    val syncRevision by CashSyncCoordinator.changed.collectAsState()
    var deletionRevision by remember { mutableIntStateOf(0) }
    var remittanceRevision by remember { mutableIntStateOf(0) }
    var accountRevision by remember { mutableIntStateOf(0) }
    val googleAccount=remember(accountRevision){GoogleAccountSession.current(context)}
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
    var agent by remember { mutableStateOf(initial?.sheet?.agentName?.takeIf { it.isNotBlank() } ?: initialSaved?.agentName?.takeIf{it.isNotBlank()} ?: defaultAgent) }
    var code by remember { mutableStateOf(initial?.sheet?.agentCode?.takeIf { it.isNotBlank() } ?: initialSaved?.agentCode?.takeIf{it.isNotBlank()} ?: defaultCode) }
    var customer by remember { mutableStateOf(initial?.customer ?: "") }
    var number by remember { mutableStateOf(initial?.invoice ?: "") }
    var amount by remember { mutableStateOf(initial?.amount ?: "") }
    var method by remember { mutableStateOf(initial?.method?.let { runCatching { PaymentMethod.valueOf(it) }.getOrNull() } ?: PaymentMethod.CASH) }
    var reference by remember { mutableStateOf(initial?.reference ?: "") }
    var paid by remember { mutableStateOf(initial?.paid ?: "") }
    var error by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    val invoices = remember { mutableStateListOf<Invoice>().apply { addAll(initial?.sheet?.invoices.orEmpty()) } }
    val companyLedger = remember(sheetId,syncRevision,deletionRevision,remittanceRevision){runCatching{store.read(sheetId).remittances}.getOrDefault(emptyList())}
    val sheet = CollectionSheet(id = sheetId, number = sheetNumber, agentCode = code, agentName = agent, date = date, invoices = invoices.toList(),remittances=companyLedger)
    val draft = CollectionDraft(sheet.copy(remittances=emptyList()),customer,number,amount,paid,method.name,reference,notes)
    LaunchedEffect(draft) {
        if (restored.isSuccess) runCatching { draftStore.save(draft) }.onFailure { notice = "تعذر حفظ المسودة" }
    }
    val receiptStore = remember(context) { ReceiptStore(context) }
    val invoicePhotoStore = remember(context) { ReceiptStore(context, invoicePhotos=true) }
    val pendingPhotoStore=remember(context){ReceiptStore(context,invoicePhotos=true,staged=true)}
    var receiptPayment by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var editInvoice by remember { mutableStateOf<Invoice?>(null) }
    editInvoice?.let { old ->
        var editedNumber by remember(old.id) { mutableStateOf(old.number) }
        var editedAmount by remember(old.id) { mutableStateOf(old.amount.toPlainString()) }
        var editedNotes by remember(old.id) { mutableStateOf(old.notes) }
        var editError by remember(old.id) { mutableStateOf("") }
        val editAmountFocus=remember(old.id){FocusRequester()};val editNotesFocus=remember(old.id){FocusRequester()}
        val nextEditAmount:()->Unit={editAmountFocus.requestFocus()};val nextEditNotes:()->Unit={editNotesFocus.requestFocus()}
        AlertDialog(onDismissRequest = { editInvoice = null }, title = { Text("تعديل الفاتورة") },
            text = { Column {
                OutlinedTextField(editedNumber,{ editedNumber = invoiceDigits(it) },label = { Text("رقم الفاتورة") },singleLine=true,modifier=Modifier.cashEnter(nextEditAmount),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Next),keyboardActions=cashKeyboardActions(nextEditAmount))
                OutlinedTextField(editedAmount,{ editedAmount = it },label = { Text("قيمة الفاتورة") },singleLine=true,modifier=Modifier.focusRequester(editAmountFocus).cashEnter(nextEditNotes),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal,imeAction=ImeAction.Next),keyboardActions=cashKeyboardActions(nextEditNotes))
                OutlinedTextField(editedNotes,{ editedNotes = it },label = { Text("الملاحظات") },modifier=Modifier.focusRequester(editNotesFocus).cashEnter(finishInput),keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),keyboardActions=cashKeyboardActions(finishInput))
                Text(editError)
            } }, confirmButton = { TextButton(onClick = {
                runCatching {
                    val i = invoices.indexOfFirst { it.id == old.id }; require(i >= 0)
                    val current = invoices[i]
                    val editedId=editedNumber.trim()
                    require(editedId==current.number||isInvoiceDigits(editedId))
                    val updated = current.copy(number = if(editedId==current.number)current.number else invoiceDigits(editedId),amount = editedAmount.toBigDecimal(),notes = editedNotes.trim())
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
        val editRefFocus=remember(old.id){FocusRequester()};val nextEditRef:()->Unit={editRefFocus.requestFocus()}
        AlertDialog(onDismissRequest = { editPayment = null }, title = { Text("تعديل تحصيل") },
            text = { Column {
                OutlinedTextField(value,{ value = it },label = { Text("المبلغ") },singleLine=true,modifier=Modifier.cashEnter(nextEditRef),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal,imeAction=ImeAction.Next),keyboardActions=cashKeyboardActions(nextEditRef))
                OutlinedTextField(ref,{ ref = it },label = { Text("الرقم المرجعي") },singleLine=true,modifier=Modifier.focusRequester(editRefFocus).cashEnter(finishInput),keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),keyboardActions=cashKeyboardActions(finishInput))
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
    var additionalPayment by remember { mutableStateOf<String?>(null) }
    additionalPayment?.let { id ->
        var extraAmount by remember(id) { mutableStateOf("") }
        var extraReference by remember(id) { mutableStateOf("") }
        var extraMethod by remember(id) { mutableStateOf(PaymentMethod.CASH) }
        var extraError by remember(id) { mutableStateOf("") }
        val extraRefFocus=remember(id){FocusRequester()};val nextExtraRef:()->Unit={extraRefFocus.requestFocus()}
        AlertDialog(onDismissRequest = { additionalPayment = null }, title = { Text("إضافة تحصيل") },
            text = { Column {
                OutlinedTextField(extraAmount,{ extraAmount = it },label = { Text("المبلغ") },singleLine=true,modifier=Modifier.cashEnter(nextExtraRef),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal,imeAction=ImeAction.Next),keyboardActions=cashKeyboardActions(nextExtraRef))
                PaymentMethod.entries.forEach { m ->
                    FilterChip(selected = extraMethod == m,onClick = { extraMethod = m },label = { Text(when(m) {
                        PaymentMethod.CASH -> "نقدي"
                        PaymentMethod.FAWRY -> "فوري"
                        PaymentMethod.OTHER -> "أخرى"
                    }) })
                }
                OutlinedTextField(extraReference,{ extraReference = it },label = { Text("الرقم المرجعي") },singleLine=true,modifier=Modifier.focusRequester(extraRefFocus).cashEnter(finishInput),keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),keyboardActions=cashKeyboardActions(finishInput))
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
    var invoicePhotoTarget by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var invoicePhotoPending by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var invoicePhotoCameraPath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var invoicePhotoReplacement by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    data class PhotoOwner(val id:String,val file:File,val pending:Boolean)
    data class PhotoEdit(val id:String,val pending:Boolean,val source:File,val old:File?,val fromExisting:Boolean)
    var photoEditor by remember { mutableStateOf<PhotoEdit?>(null) }
    var photoViewer by remember { mutableStateOf<PhotoOwner?>(null) }
    var replaceChoice by remember { mutableStateOf<PhotoOwner?>(null) }
    var photoPreparing by remember { mutableStateOf(false) }
    var photoWorkingText by remember { mutableStateOf("جاري تجهيز الصورة") }
    val photoScope=rememberCoroutineScope()
    LaunchedEffect(context){kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){runCatching{InvoicePhotoIO.cleanAbandoned(context)}}}
    val photoReady=invoicePhotoTarget==null && !photoPreparing && photoEditor==null
    fun photoStore(pending:Boolean)=if(pending)pendingPhotoStore else invoicePhotoStore
    fun ownsPhotoTarget(id:String,pending:Boolean)=if(pending)id==sheetId else invoices.any{it.id==id}
    fun clearPhotoPicker(){invoicePhotoTarget=null;invoicePhotoPending=false;invoicePhotoReplacement=null}
    fun preparePhoto(uri:android.net.Uri,id:String,pending:Boolean,old:File?,cameraFile:File?=null){
        photoWorkingText="جاري تجهيز الصورة";photoPreparing=true
        photoScope.launch{
            var staged:File?=null
            try{
                require(ownsPhotoTarget(id,pending))
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){staged=InvoicePhotoIO.stage(context,uri)}
                require(ownsPhotoTarget(id,pending));CashVault.checkActive(context)
                photoEditor=PhotoEdit(id,pending,requireNotNull(staged),old,false);staged=null
            }catch(e:Exception){notice="تعذر فتح صورة الفاتورة"}
            finally{staged?.delete();cameraFile?.delete();photoPreparing=false}
        }
    }
    fun editSavedPhoto(owner:PhotoOwner){
        if(!photoReady)return
        photoViewer=null;photoWorkingText="جاري تجهيز الصورة";photoPreparing=true
        photoScope.launch{
            var staged:File?=null
            try{
                require(ownsPhotoTarget(owner.id,owner.pending))
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){staged=photoStore(owner.pending).stageForEditing(owner.id,owner.file)}
                require(ownsPhotoTarget(owner.id,owner.pending));CashVault.checkActive(context)
                photoEditor=PhotoEdit(owner.id,owner.pending,requireNotNull(staged),owner.file,true);staged=null
            }catch(e:Exception){notice="تعذر فتح الصورة للتعديل"}
            finally{staged?.delete();photoPreparing=false}
        }
    }
    var invoicePhotoRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(syncRevision){
        savedIds=store.ids();customers=customerStore.read();receiptRevision++;invoicePhotoRevision++
        val marker=PermanentDeletion.read(context.filesDir)
        val filtered=marker.filter(sheet)
        if(filtered==null){
            sheetId=UUID.randomUUID().toString();sheetNumber=store.nextNumber();date=LocalDate.now()
            invoices.clear();customer="";number="";amount="";paid="";reference="";notes="";error=""
            agent=defaultAgent;code=defaultCode;method=PaymentMethod.CASH
        }else if(filtered.copy(remittances=emptyList())!=sheet.copy(remittances=emptyList())){invoices.clear();invoices.addAll(filtered.invoices)}
    }
    var pendingInvoicePhotoDelete by remember { mutableStateOf<Triple<String,File,Boolean>?>(null) }
    pendingInvoicePhotoDelete?.let { (invoiceId,file,isPending) ->
        AlertDialog(onDismissRequest={pendingInvoicePhotoDelete=null},title={Text("حذف صورة الفاتورة؟")},
            text={Text("سيتم إزالة هذه الصورة فقط؛ الفاتورة ومبالغ التحصيل محفوظة.")},
            confirmButton={TextButton(onClick={
                pendingInvoicePhotoDelete=null
                photoWorkingText="جاري حذف الصورة";photoPreparing=true
                photoScope.launch{
                    try{
                        require(ownsPhotoTarget(invoiceId,isPending))
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){photoStore(isPending).remove(invoiceId,file)}
                        invoicePhotoRevision++;notice="تم حذف الصورة"
                    }catch(e:Exception){notice="تعذر حذف الصورة"}finally{photoPreparing=false}
                }
            }){Text("حذف")}},dismissButton={TextButton(onClick={pendingInvoicePhotoDelete=null}){Text("إلغاء")}})
    }
    val pickInvoicePhoto=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri ->
        val id=invoicePhotoTarget;val pending=invoicePhotoPending;val old=invoicePhotoReplacement?.let{File(it)}
        clearPhotoPicker()
        if(uri!=null&&id!=null)preparePhoto(uri,id,pending,old)
    }
    val captureInvoicePhoto=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){success ->
        val file=invoicePhotoCameraPath?.let{File(it)}
        val id=invoicePhotoTarget;val pending=invoicePhotoPending;val old=invoicePhotoReplacement?.let{File(it)}
        invoicePhotoCameraPath=null;clearPhotoPicker()
        if(success&&file!=null&&id!=null){
            runCatching{InvoicePhotoIO.uri(context,file)}.onSuccess{uri->preparePhoto(uri,id,pending,old,file)}.onFailure{file.delete();notice="تعذر فتح الصورة"}
        }else file?.delete()
    }
    fun addInvoicePhoto(id:String,fromCamera:Boolean,forDraft:Boolean=false,replace:File?=null){
        if(!photoReady)return
        runCatching{
            require(ownsPhotoTarget(id,forDraft))
            if(replace!=null)require(replace in photoStore(forDraft).list(id))
            if(forDraft){draftStore.save(draft)}
            else{store.save(sheet);draftStore.save(draft);savedIds=store.ids()}
            invoicePhotoTarget=id;invoicePhotoPending=forDraft;invoicePhotoReplacement=replace?.absolutePath
            if(fromCamera){
                val dir=File(context.cacheDir,"receipt-camera").apply{mkdirs()}
                val file=File.createTempFile("invoice-", ".jpg", dir)
                invoicePhotoCameraPath=file.absolutePath
                captureInvoicePhoto.launch(InvoicePhotoIO.uri(context,file))
            }else pickInvoicePhoto.launch(arrayOf("image/jpeg","image/png","image/webp"))
        }.onFailure{
            invoicePhotoCameraPath?.let{File(it).delete()};invoicePhotoCameraPath=null;clearPhotoPicker()
            notice="تعذر حفظ الكشف أو فتح اختيار صورة الفاتورة"
        }
    }
    photoEditor?.let{ edit ->
        DisposableEffect(edit.source){onDispose{edit.source.delete()}}
        InvoicePhotoEditor(edit.source,edit.fromExisting,onDismiss={photoEditor=null},onSave={result->
            require(ownsPhotoTarget(edit.id,edit.pending))
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                CashVault.checkActive(context)
                val photos=photoStore(edit.pending)
                val uri=InvoicePhotoIO.uri(context,result)
                if(edit.old==null)photos.add(edit.id,uri) else photos.replace(edit.id,edit.old,uri)
            }
            invoicePhotoRevision++;notice=if(edit.old==null)"تم إرفاق صورة الفاتورة" else "تم تحديث صورة الفاتورة"
            photoEditor=null
        })
    }
    photoViewer?.let{ owner ->
        InvoicePhotoViewer(owner.file,onDismiss={photoViewer=null},onEdit={editSavedPhoto(owner)},onReplace={photoViewer=null;replaceChoice=owner},onDelete={photoViewer=null;pendingInvoicePhotoDelete=Triple(owner.id,owner.file,owner.pending)})
    }
    replaceChoice?.let{ owner ->
        AlertDialog(onDismissRequest={replaceChoice=null},title={Text("استبدال صورة الفاتورة")},text={Text("الصورة الحالية هتفضل محفوظة لحد اعتماد الصورة الجديدة.")},
            confirmButton={TextButton(onClick={replaceChoice=null;addInvoicePhoto(owner.id,false,owner.pending,owner.file)}){Text("اختيار صورة")}},
            dismissButton={Row{TextButton(onClick={replaceChoice=null;addInvoicePhoto(owner.id,true,owner.pending,owner.file)}){Text("تصوير")};TextButton(onClick={replaceChoice=null}){Text("إلغاء")}}})
    }
    if(photoPreparing)AlertDialog(onDismissRequest={},title={Text(photoWorkingText)},text={Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){CircularProgressIndicator(Modifier.size(24.dp));Text("لحظات…")}},confirmButton={})
    var backupEncrypt by remember { mutableStateOf(false) }
    var backupPassword by remember { mutableStateOf("") }
    var cloudBusy by remember { mutableStateOf(false) }
    var cloudRestore by remember { mutableStateOf(false) }
    var pendingRestoreFile by remember { mutableStateOf<File?>(null) }
    var pendingRestoreCloud by remember { mutableStateOf(false) }
    var restorePassword by remember { mutableStateOf("") }
    var restorePasswordError by remember { mutableStateOf("") }
    val agentSignatureStore=remember(context){AgentSignatureStore(context)}
    var signatureRevision by remember{mutableIntStateOf(0)}
    var signatureBusy by remember{mutableStateOf(false)}
    var signatureOwnerName by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf<String?>(null)}
    var signatureOwnerCode by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf<String?>(null)}
    val signatureScope=rememberCoroutineScope()
    val choosePersonalSignature=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val ownerName=signatureOwnerName;val ownerCode=signatureOwnerCode
        signatureOwnerName=null;signatureOwnerCode=null
        if(uri!=null&&ownerName!=null&&ownerCode!=null&&ownerName==defaultAgent.trim()&&ownerCode==defaultCode.trim()){
            signatureBusy=true
            signatureScope.launch{
                val result=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){runCatching{agentSignatureStore.save(ownerName,ownerCode,uri)}}
                signatureBusy=false
                if(result.isSuccess){signatureRevision++;notice="تم حفظ التوقيع الشخصي على الجهاز"}else notice="تعذر قراءة صورة التوقيع. اختر PNG أو JPEG أو WebP."
            }
        }
    }
    val driveSession = remember(activity) { GoogleDriveSession(activity) }
    fun discardPendingRestore() {
        pendingRestoreFile?.delete()
        pendingRestoreFile = null
        restorePassword = ""
        restorePasswordError = ""
    }
    fun restorePrepared(file: File, password: String, fromCloud: Boolean) {
        cloudBusy = true
        Thread {
            val result = runCatching {
                val zip = File.createTempFile("restore-", ".zip", context.cacheDir)
                try {
                    zip.outputStream().use { BackupEnvelope.decode(file,it,password) }
                    zip.inputStream().use { BackupRestore.restore(context,it,trustedLegacy=fromCloud) }
                } finally { zip.delete() }
            }
            activity.runOnUiThread {
                if (activity.isDestroyed) {
                    file.delete()
                    return@runOnUiThread
                }
                cloudBusy = false
                if (result.isSuccess) {
                    file.delete()
                    discardPendingRestore()
                    savedIds = store.ids()
                    customers = customerStore.read()
                    notice = if (fromCloud) "تمت الاستعادة من Google Drive" else "تمت استعادة النسخة الاحتياطية"
                    activity.recreate()
                } else if (result.exceptionOrNull() is javax.crypto.AEADBadTagException && pendingRestoreFile == file) {
                    // Keep the already downloaded encrypted file for retry, never the decrypted data.
                    restorePasswordError = "كلمة المرور غير صحيحة أو النسخة تالفة."
                } else {
                    file.delete()
                    discardPendingRestore()
                    notice = "تعذرت الاستعادة: النسخة غير صالحة أو توجد بيانات مختلفة بالفعل"
                }
            }
        }.start()
    }
    fun inspectPrepared(file: File, fromCloud: Boolean) {
        val format = runCatching { BackupEnvelope.format(file) }.getOrNull()
        if (format == null) {
            file.delete()
            cloudBusy = false
            notice = "الملف ليس نسخة احتياطية صالحة من CashTracker"
        } else if (format == BackupEnvelope.Format.ENCRYPTED) {
            discardPendingRestore()
            pendingRestoreFile = file
            pendingRestoreCloud = fromCloud
            cloudBusy = false
        } else {
            restorePrepared(file,"",fromCloud)
        }
    }
    pendingRestoreFile?.let { file ->
        AlertDialog(
            onDismissRequest={ if (!cloudBusy) discardPendingRestore() },
            title={Text("النسخة مشفرة")},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("أدخل كلمة مرور هذه النسخة لاستعادتها.")
                OutlinedTextField(restorePassword,{restorePassword=it;restorePasswordError=""},
                    label={Text("كلمة المرور")},singleLine=true,enabled=!cloudBusy,
                    visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    isError=restorePasswordError.isNotEmpty(),modifier=Modifier.fillMaxWidth())
                if(restorePasswordError.isNotEmpty())Text(restorePasswordError,color=MaterialTheme.colorScheme.error)
                if(cloudBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
            }},
            confirmButton={TextButton(enabled=!cloudBusy&&restorePassword.length>=8,
                onClick={restorePrepared(file,restorePassword,pendingRestoreCloud)}){Text("استعادة")}},
            dismissButton={TextButton(enabled=!cloudBusy,onClick={discardPendingRestore()}){Text("إلغاء")}}
        )
    }
    DisposableEffect(Unit) {
        onDispose { pendingRestoreFile?.delete() }
    }
    fun persistForBackup(): Boolean {
        val saved = runCatching { draftStore.save(draft); if(invoices.isNotEmpty()||sheetId in store.ids())store.save(sheet); Unit }
        if (saved.isFailure) notice = "تعذر حفظ البيانات"
        return saved.isSuccess
    }
    fun runCloud(token: String) {
        val restore = cloudRestore
        val encrypt = backupEncrypt
        val password = if (encrypt) backupPassword else ""
        if (!restore && (!persistForBackup() || (encrypt && password.length<8))) {
            cloudBusy = false
            if (encrypt && password.length<8) notice="أدخل كلمة مرور من 8 أحرف على الأقل"
            return
        }
        Thread {
            val result = runCatching {
                val a=GoogleAccountSession.current(context)?:error("Account required")
                val drive = DriveBackupStore(token,checkActive={CashVault.checkActive(context);check(GoogleAccountSession.current(context)?.uid==a.uid)})
                drive.verifyAccount(a.email)
                if (restore) {
                    val downloaded = File.createTempFile("cloud-restore-", ".backup", context.cacheDir)
                    try { drive.downloadLatest(downloaded); downloaded }
                    catch (e: Exception) { downloaded.delete(); throw e }
                } else {
                    val payload = File.createTempFile("cloud-", if(encrypt) ".ctbackup" else ".zip", context.cacheDir)
                    val zip = File.createTempFile("cloud-stage-", ".zip", context.cacheDir)
                    try {
                        zip.outputStream().use { BackupExport.write(context,it) }
                        payload.outputStream().use { BackupEnvelope.encode(zip,it,encrypt,password) }
                        drive.upload(payload)
                        null
                    } finally { payload.delete(); zip.delete() }
                }
            }
            activity.runOnUiThread {
                if (activity.isDestroyed) {
                    result.getOrNull()?.delete()
                    return@runOnUiThread
                }
                if (result.isSuccess) {
                    if (restore) inspectPrepared(checkNotNull(result.getOrNull()),true)
                    else {
                        cloudBusy = false
                        notice = if (encrypt) "تم رفع النسخة المشفرة إلى Google Drive" else "تم رفع النسخة الاحتياطية إلى Google Drive"
                    }
                } else {
                    cloudBusy = false
                    notice = "تعذر تنفيذ العملية على Google Drive؛ تحقق من الاتصال ووجود نسخة احتياطية"
                }
            }
        }.start()
    }
    val driveConsent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            runCatching { driveSession.complete(result.data) }.onSuccess { runCloud(it) }.onFailure { cloudBusy = false; notice = "تعذر تفويض Google Drive" }
        } else { cloudBusy = false; notice = "تم إلغاء التفويض" }
    }
    fun startCloud(restore: Boolean) {
        if(GoogleAccountSession.current(context)==null){notice="سجّل الدخول بحساب Google أولًا";return}
        cloudRestore = restore
        cloudBusy = true
        driveSession.authorize({ runCloud(it) }, { pending ->
            driveConsent.launch(androidx.activity.result.IntentSenderRequest.Builder(pending.intentSender).build())
        }, { cloudBusy = false; notice = "تعذر الاتصال بحساب Google" })
    }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if(uri != null) {
            val encrypt = backupEncrypt
            val password = if(encrypt) backupPassword else ""
            if (persistForBackup() && (!encrypt || password.length>=8)) {
                cloudBusy=true
                Thread {
                    val result=runCatching {
                        val temp = File.createTempFile("backup-", ".zip",context.cacheDir)
                        try {
                            temp.outputStream().use { BackupExport.write(context,it) }
                            CashVault.checkActive(context)
                            requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { out ->
                                BackupEnvelope.encode(temp,out,encrypt,password)
                            }
                        } finally { temp.delete() }
                    }
                    activity.runOnUiThread {
                        if(activity.isDestroyed) return@runOnUiThread
                        cloudBusy=false
                        notice=if(result.isSuccess) "تم تصدير النسخة الاحتياطية" else "تعذر تصدير النسخة الاحتياطية"
                    }
                }.start()
            }
        }
    }
    val restoreBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri != null) {
            cloudBusy=true
            Thread {
                val result=runCatching {
                    val temp=File.createTempFile("restore-source-", ".backup",context.cacheDir)
                    try {
                        requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                            temp.outputStream().use { BackupEnvelope.copyBounded(input,it) }
                        }
                        temp
                    } catch (e: Exception) { temp.delete(); throw e }
                }
                activity.runOnUiThread {
                    if(activity.isDestroyed) {
                        result.getOrNull()?.delete()
                        return@runOnUiThread
                    }
                    if(result.isSuccess) inspectPrepared(result.getOrThrow(),false)
                    else { cloudBusy=false;notice="تعذر قراءة النسخة الاحتياطية" }
                }
            }.start()
        }
    }
    var includeReceipts by remember(sheetId) { mutableStateOf(false) }
    var includeRemitReceipts by remember(sheetId){mutableStateOf(false)}
    var exportSheet by remember { mutableStateOf<CollectionSheet?>(null) }
    var exportIncludeReceipts by remember { mutableStateOf(false) }
    var exportIncludeRemitReceipts by remember{mutableStateOf(false)}
    var exportOutputOptions by remember { mutableStateOf(CollectionOutputOptions()) }
    var includeInvoicePhotos by remember { mutableStateOf(true) }
    var includeAgentSignature by remember { mutableStateOf(false) }
    var closeBlankRows by remember { mutableStateOf(true) }
    fun pdfInvoicePhotos(target:CollectionSheet,include:Boolean):List<Pair<String,File>> =
        if(include)target.invoices.flatMap{invoice->
            invoicePhotoStore.list(invoice.id).map{file->(invoice.customer.name+" — "+invoice.number) to file}
        }else emptyList()
    fun manualOutputOptions(target:CollectionSheet)=CollectionOutputOptions(
        if(includeAgentSignature)requireNotNull(agentSignatureStore.matching(target.agentName,target.agentCode)){"Signature not available for this representative"}else null,
        closeBlankRows,
        pdfInvoicePhotos(target,includeInvoicePhotos)
    )
    var showPrintOptions by remember { mutableStateOf(false) }
    var printTarget by remember { mutableStateOf<CollectionSheet?>(null) }
    fun requestPrint(target:CollectionSheet){
        includeReceipts=false;includeRemitReceipts=false;closeBlankRows=true;includeInvoicePhotos=true
        includeAgentSignature=runCatching{agentSignatureStore.matching(target.agentName,target.agentCode)!=null}.getOrDefault(false)
        printTarget=target;showPrintOptions=true
    }

    fun pdfReceipts(target:CollectionSheet,include:Boolean):List<Pair<String,File>> =
        if(include)target.invoices.flatMap{invoice->invoice.payments.flatMap{payment->
            receiptStore.list(payment.id).map{file->(invoice.customer.name+" — "+invoice.number+" — "+payment.reference) to file}
        }} else emptyList()
    fun pdfRemittanceReceipts(target:CollectionSheet,include:Boolean):List<Pair<String,File>> =
        if(include)target.remittances.flatMap{r->receiptStore.list(r.id).map{f->("كشف "+target.number+" — "+cashMoney(r.amount)+" — "+r.date) to f}}else emptyList()
    data class DrivePdfRequest(val target:CollectionSheet,val receipts:Boolean,val remitReceipts:Boolean,val account:GoogleAccountSession.Account,val outputOptions:CollectionOutputOptions)
    var drivePdfRequest by remember{mutableStateOf<DrivePdfRequest?>(null)}
    fun failDrivePdf(message:String){drivePdfRequest=null;cloudBusy=false;notice=message}
    fun runDrivePdf(token:String){
        val request=drivePdfRequest?:run{failDrivePdf("انتهت جلسة التصدير. اختر الكشف مرة أخرى.");return}
        if(GoogleAccountSession.current(context)?.uid!=request.account.uid){
            failDrivePdf("تم تغيير حساب Google؛ أعد اختيار الكشف.");return
        }
        Thread{
            val result=runCatching{
                val drive=DriveBackupStore(token,checkActive={CashVault.checkActive(context);check(GoogleAccountSession.current(context)?.uid==request.account.uid)})
                drive.verifyAccount(request.account.email)
                require(GoogleAccountSession.current(context)?.uid==request.account.uid)
                val temporary=File.createTempFile("cash-pdf-", ".pdf",context.cacheDir)
                try{
                    temporary.outputStream().use{out->CollectionSheetPdf.write(context,request.target,out,pdfReceipts(request.target,request.receipts),pdfRemittanceReceipts(request.target,request.remitReceipts),request.outputOptions)}
                    require(GoogleAccountSession.current(context)?.uid==request.account.uid)
                    drive.uploadPdf(temporary,CashPdfExportPolicy.fileName(request.target.number,request.target.date.toString()))
                }finally{temporary.delete()}
            }
            activity.runOnUiThread{
                if(!activity.isDestroyed){
                    drivePdfRequest=null;cloudBusy=false
                    if(result.isSuccess){
                        notice=""
                        android.widget.Toast.makeText(context,"تم حفظ PDF في Google Drive · CashTracker PDF",android.widget.Toast.LENGTH_LONG).show()
                    }else notice="تعذر رفع PDF إلى Google Drive. تحقق من الحساب والاتصال وحاول مرة أخرى."
                }
            }
        }.start()
    }
    val pdfDriveConsent=rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()){result->
        if(result.resultCode==android.app.Activity.RESULT_OK)
            runCatching{driveSession.complete(result.data)}.onSuccess{runDrivePdf(it)}
                .onFailure{failDrivePdf("تعذر تفويض Google Drive")}
        else failDrivePdf("تم إلغاء رفع PDF")
    }
    fun startDrivePdf(target:CollectionSheet,receipts:Boolean,remitReceipts:Boolean,outputOptions:CollectionOutputOptions){
        val expected=GoogleAccountSession.current(context)?:run{notice="سجّل الدخول بحساب Google أولًا";return}
        if(cloudBusy)return
        drivePdfRequest=DrivePdfRequest(target,receipts,remitReceipts,expected,outputOptions)
        showPrintOptions=false;cloudBusy=true;notice=""
        runCatching{
            driveSession.authorize(::runDrivePdf,{pending->
                runCatching{pdfDriveConsent.launch(androidx.activity.result.IntentSenderRequest.Builder(pending.intentSender).build())}
                    .onFailure{failDrivePdf("تعذر فتح تفويض Google Drive")}
            },{failDrivePdf("تعذر الاتصال بحساب Google")})
        }.onFailure{failDrivePdf("تعذر بدء رفع PDF")}
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val snapshot = exportSheet
        if (uri != null && snapshot != null) {
            runCatching {
                val bytes = java.io.ByteArrayOutputStream().also { CollectionSheetPdf.write(context, snapshot, it, receipts = pdfReceipts(snapshot,exportIncludeReceipts),remittanceReceipts=pdfRemittanceReceipts(snapshot,exportIncludeRemitReceipts),options=exportOutputOptions) }.toByteArray()
                requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
            }.onSuccess { notice = "تم تصدير PDF" }.onFailure { notice = "تعذر تصدير PDF، راجع طول البيانات" }
        }
        exportSheet = null;exportOutputOptions=CollectionOutputOptions()
    }

    // Generate the exact selected document once; save one independent PNG per PDF page.
    var pendingImageExport by remember{mutableStateOf<CollectionImageExport.Prepared?>(null)}
    val imageExportScope=rememberCoroutineScope()
    var showImagePreview by remember{mutableStateOf(false)}
    var imagePreparing by remember{mutableStateOf(false)}
    fun clearImageExport(){
        showImagePreview=false;imagePreparing=false;pendingImageExport?.dispose();pendingImageExport=null;cloudBusy=false
    }
    DisposableEffect(Unit){onDispose{pendingImageExport?.dispose()}}
    val imageFilePicker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")){uri->
        val prepared=pendingImageExport
        if(uri==null||prepared==null)clearImageExport()
        else imageExportScope.launch{
            val result=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){runCatching{CollectionImageExport.saveSingle(context,prepared,uri)}}
            clearImageExport()
            notice=if(result.isSuccess)"تم حفظ صورة الكشف PNG" else "تعذر حفظ صورة الكشف"
        }
    }
    val imageFolderPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        val prepared=pendingImageExport
        if(uri==null||prepared==null)clearImageExport()
        else imageExportScope.launch{
            val result=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){runCatching{CollectionImageExport.saveAll(context,prepared,uri)}}
            clearImageExport()
            notice=if(result.isSuccess)"تم حفظ "+result.getOrThrow()+" صور PNG في المجلد المحدد" else "تعذر حفظ صور الكشف"
        }
    }
    fun startImageExport(target:CollectionSheet,receipts:Boolean,remitReceipts:Boolean,options:CollectionOutputOptions){
        if(cloudBusy)return
        showPrintOptions=false;cloudBusy=true;imagePreparing=true;notice=""
        imageExportScope.launch{
            val result=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){runCatching{
                CollectionImageExport.prepare(context,target,pdfReceipts(target,receipts),pdfRemittanceReceipts(target,remitReceipts),options)
            }}
            result.onSuccess{prepared->
                pendingImageExport=prepared
                imagePreparing=false;showImagePreview=true
            }.onFailure{clearImageExport();notice="تعذر تجهيز صورة الكشف"}
        }
    }
    if(showImagePreview)pendingImageExport?.let{prepared->
        CashDocumentImagePreview(prepared,onDismiss={clearImageExport()},onSave={
            showImagePreview=false
            runCatching{
                if(prepared.pages==1)imageFilePicker.launch(prepared.baseName+".png")
                else imageFolderPicker.launch(null)
            }.onFailure{clearImageExport();notice="تعذر فتح مكان حفظ الصور"}
        })
    }
    var section by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(if(defaultAgent.isBlank() || defaultCode.isBlank()) 8 else 3) }
    var editorReturn by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(3) }
    fun enterEditor(){
        if(section!=0)editorReturn=CashNavigationPolicy.editorOrigin(section)
        section=0
    }

    LaunchedEffect(incoming,cloudBusy){
        if(incoming==null||cloudBusy)return@LaunchedEffect
        val expected=UpdateNoticeCenter.tapCode(context,incoming)
        if(expected!=null){section=9;updateSession.check(true,expected)}
        else if(incoming.action==CashNoticeInbox.OPEN)section=10
        consumeNotice()
    }
    var historyCustomer by remember { mutableStateOf<Customer?>(null) }
    var deleteSheet by remember { mutableStateOf<CollectionSheet?>(null) }
    var deleteStep by remember { mutableIntStateOf(1) }
    var deleting by remember { mutableStateOf(false) }
    val deletionScope=rememberCoroutineScope()
    fun finishDeletion(){
        savedIds=store.ids();deletionRevision++;receiptRevision++;invoicePhotoRevision++
        previewFile=null;editInvoice=null;editPayment=null;additionalPayment=null
        printTarget=null;exportSheet=null;exportOutputOptions=CollectionOutputOptions();pendingImageExport?.dispose();pendingImageExport=null;showImagePreview=false;showPrintOptions=false;historyCustomer=null
        notice=if(CashSyncPrefs.linked(context))"تم الحذف محليًا؛ يلزم إكمال المزامنة لتنظيف نسخ Drive" else "تم الحذف النهائي من بيانات التطبيق"
    }
    pendingDelete?.let { (invoiceId,paymentId) ->
        val row=invoices.firstOrNull{it.id==invoiceId}
        val payment=row?.payments?.firstOrNull{it.id==paymentId}
        if(row!=null&&(paymentId==null||payment!=null)){
            AlertDialog(onDismissRequest={if(!deleting)pendingDelete=null},title={Text("تأكيد الحذف النهائي")},
                text={Text(if(payment!=null)"حذف تحصيل "+cashMoney(payment.amount)+" من فاتورة "+row.number+" نهائيًا مع إيصالاته؟ لا يمكن استعادته."
                    else "حذف فاتورة "+row.number+" بكل تحصيلاتها ومرفقاتها نهائيًا؟ لا يمكن استعادتها.")},
                confirmButton={TextButton(enabled=!cloudBusy&&!deleting,onClick={
                    deleting=true;deletionScope.launch{
                    val result=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){runCatching{PermanentDeletion.delete(context,sheet,invoiceId,paymentId)}}
                    val filtered=PermanentDeletion.read(context.filesDir).filter(sheet)
                    if(filtered!=null&&filtered!=sheet){invoices.clear();invoices.addAll(filtered.invoices);finishDeletion()}
                    if(result.isFailure)notice="تعذر إكمال تنظيف جميع النسخ؛ سيُعاد التحقق عند فتح التطبيق"
                    pendingDelete=null;deleting=false
                    }
                }){Text(if(deleting)"جارٍ الحذف..." else "حذف نهائي",color=MaterialTheme.colorScheme.error)}},
                dismissButton={TextButton(enabled=!deleting,onClick={pendingDelete=null}){Text("إلغاء")}})
        }
    }
    deleteSheet?.let { target ->
        AlertDialog(onDismissRequest={if(!deleting){deleteSheet=null;deleteStep=1}},
            title={Text(if(deleteStep==1)"حذف كشف الفواتير نهائيًا؟" else "تأكيد أخير للحذف")},
            text={Text(if(deleteStep==1)"كشف "+target.number+" · "+target.date+"\n"+target.invoices.size+" فاتورة، "+target.invoices.sumOf{it.payments.size}+" تحصيل\nإجمالي التحصيل: "+cashMoney(target.paid)
                else "سيُحذف الكشف بكل الفواتير والتحصيلات والمرفقات، بلا سلة محذوفات. لا يمكن التراجع."+if(target.id==sheetId)" ستُحذف أيضًا مسودته الحالية." else "")},
            confirmButton={TextButton(enabled=!cloudBusy&&!deleting,onClick={
                if(deleteStep==1)deleteStep=2
                else{
                    deleting=true;deletionScope.launch{
                    val result=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){runCatching{PermanentDeletion.delete(context,target)}}
                    if(target.id in PermanentDeletion.read(context.filesDir).sheets){
                        if(target.id==sheetId){
                            sheetId=UUID.randomUUID().toString();sheetNumber=store.nextNumber();date=LocalDate.now()
                            agent=defaultAgent;code=defaultCode;invoices.clear()
                            customer="";number="";amount="";paid="";reference="";notes="";error="";method=PaymentMethod.CASH
                        }
                        finishDeletion()
                    }
                    if(result.isFailure)notice="تعذر إكمال تنظيف جميع النسخ؛ سيُعاد التحقق عند فتح التطبيق"
                    deleteSheet=null;deleteStep=1;deleting=false
                    }
                }
            }){Text(if(deleting)"جارٍ الحذف..." else if(deleteStep==1)"متابعة" else "حذف نهائي",color=MaterialTheme.colorScheme.error)}},
            dismissButton={TextButton(enabled=!deleting,onClick={deleteSheet=null;deleteStep=1}){Text("إلغاء")}})
    }
    fun hasPendingInvoice() = customer.isNotBlank()||number.isNotBlank()||amount.isNotBlank()||paid.isNotBlank()||notes.isNotBlank()||reference.isNotBlank()||pendingPhotoStore.list(sheetId).isNotEmpty()
    // Preserve an unchanged historical header; new or edited representative codes must be numeric.
    fun validSheetAgentCode():Boolean = isInvoiceDigits(code) || (code.isNotBlank() && sheetId in savedIds && runCatching{store.read(sheetId).agentCode==code}.getOrDefault(false))
    var remitTarget by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var remitHistory by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    fun openRemittance(target:CollectionSheet){
        if(cloudBusy||deleting)return
        val saved=runCatching{store.read(target.id)}.getOrNull()
        if(saved==null||(target.id==sheetId&&(hasPendingInvoice()||saved.copy(remittances=emptyList())!=sheet.copy(remittances=emptyList())))){
            notice="احفظ الكشف وتعديلاته أولًا قبل تسجيل التوريد";return
        }
        if(saved.pendingRemittance.signum()<=0){remitHistory=saved.id;return}
        remitTarget=saved.id
    }
    remitTarget?.let{id->
        val saved=remember(id,remittanceRevision,syncRevision,deletionRevision){runCatching{store.read(id)}.getOrNull()}
        if(saved!=null&&saved.pendingRemittance.signum()>0)CashRemitDialog(saved,{remitTarget=null}){value,uri->
            require(!cloudBusy&&!deleting)
            store.addRemittance(id,value,uri)
            savedIds=store.ids();remittanceRevision++;remitTarget=null;notice="تم حفظ التوريد"
        }else LaunchedEffect(id){remitTarget=null}
    }
    remitHistory?.let{id->
        val saved=remember(id,remittanceRevision,syncRevision,deletionRevision){runCatching{store.read(id)}.getOrNull()}
        if(saved!=null)CashRemittanceHistory(saved,receiptStore,{file->remitHistory=null;previewFile=file},{rid->
            require(!cloudBusy&&!deleting)
            store.deleteRemittance(id,rid);savedIds=store.ids();remittanceRevision++;deletionRevision++;receiptRevision++
            printTarget=null;exportSheet=null;exportOutputOptions=CollectionOutputOptions();pendingImageExport?.dispose();pendingImageExport=null;showImagePreview=false;showPrintOptions=false;previewFile=null
            notice="تم حذف التوريد وتحديث المتبقي"
        },{remitHistory=null})else LaunchedEffect(id){remitHistory=null}
    }
    var recordsTab by remember { mutableIntStateOf(0) }

    fun addCollectionToDraft(){
            runCatching {
                val value = amount.toBigDecimal()
                val payment = if (paid.isBlank()) BigDecimal.ZERO else paid.toBigDecimal()
                require(payment.signum() >= 0)
                require(isInvoiceDigits(number.trim()))
                val invoice = Invoice(customer = Customer(name = customer.trim()), number = invoiceDigits(number), amount = value,
                    payments = if (payment.signum() == 0) emptyList() else listOf(Payment(amount = payment, method = method, reference = if(method==PaymentMethod.CASH) "" else reference.trim())), notes=notes.trim())
                require(invoices.none { CatalogSearch.normalize(it.customer.name) == CatalogSearch.normalize(invoice.customer.name) && it.number == invoice.number })
                val savedCustomer = customerStore.add(invoice.customer.name)
                customers = customerStore.read()
                val recorded=invoice.copy(customer = savedCustomer)
                val promoted=pendingPhotoStore.promote(sheetId,recorded.id)
                try{
                    draftStore.save(CollectionDraft(sheet.copy(invoices=invoices.toList()+recorded,remittances=emptyList()),"","","","",PaymentMethod.CASH.name,"",""))
                    invoices.add(recorded)
                    if(promoted)invoicePhotoRevision++
                }catch(e:Exception){if(promoted)pendingPhotoStore.undoPromote(sheetId,recorded.id);throw e}
            }.onSuccess { customer = ""; number = ""; amount = ""; paid = ""; reference = ""; notes = ""; error = ""; method=PaymentMethod.CASH;finishInput();android.widget.Toast.makeText(context,"تمت إضافة التحصيل للسجل",android.widget.Toast.LENGTH_SHORT).show() }
                .onFailure { error = if(!isInvoiceDigits(number.trim())) "رقم الفاتورة يجب أن يحتوي على أرقام فقط" else "راجع البيانات وتأكد من عدم تكرار الفاتورة" }
    }

    fun saveCurrentSheet(){
        if(hasPendingInvoice()){notice="أضف الفاتورة الحالية أولًا، ثم احفظ الكشف";return}
        runCatching { require(agent.isNotBlank()&&validSheetAgentCode()&&sheet.number.isNotBlank());store.save(sheet) }
            .onSuccess {
                savedIds=store.ids();notice="";historyCustomer=null;section=1
                android.widget.Toast.makeText(context,"تم حفظ الكشف",android.widget.Toast.LENGTH_SHORT).show()
            }
            .onFailure { notice=if(it is DuplicateCollectionNumberException) "رقم الكشف موجود بالفعل؛ افتح الكشف الموجود" else "تعذر الحفظ؛ راجع رقم الكشف واسم وكود المندوب والبيانات" }
    }
    var editorStartsWithRecords by remember { mutableStateOf(false) }
    var recordsOnly by remember(sheetId,editorStartsWithRecords){mutableStateOf(editorStartsWithRecords)}
    var numberPicker by remember { mutableStateOf(false) }
    var numberChoice by remember { mutableStateOf("") }
    fun persistCurrentForSwitch(){
        // Never create an empty saved sheet simply because a suggested number exists.
        if(invoices.isNotEmpty()||sheetId in store.ids()){
            require((sheet.number.isNotBlank()||sheetId in store.ids())&&agent.isNotBlank()&&validSheetAgentCode())
            store.save(sheet)
        }
    }
    fun openSavedSheet(id:String) {
        val previous=runCatching{store.read(id)}.getOrElse{notice="تعذر قراءة الكشف";return}
        if(id==sheetId){
            // Rehydrate the saved identity even if a stale draft lost its header.
            val missingHeader=sheetNumber.isBlank()
            sheetNumber=previous.number.ifBlank{sheetNumber}
            if(missingHeader||agent.isBlank())agent=previous.agentName
            if(missingHeader||code.isBlank())code=previous.agentCode
            if(missingHeader)date=previous.date
            // Retain legitimate draft edits and any unfinished invoice on the same sheet.
            historyCustomer=null;notice="";editorStartsWithRecords=true;recordsOnly=true;enterEditor();numberPicker=false
            return
        }
        if(hasPendingInvoice()){notice="أكمل الفاتورة الحالية قبل فتح كشف آخر";return}
        runCatching{
            persistCurrentForSwitch()
            previous
        }.onSuccess { old ->
            savedIds=store.ids();sheetId=old.id;sheetNumber=old.number;date=old.date
            agent=old.agentName;code=old.agentCode
            invoices.clear();invoices.addAll(old.invoices)
            customer="";number="";amount="";paid="";reference="";notes="";error="";method=PaymentMethod.CASH
            historyCustomer=null;notice="";editorStartsWithRecords=true;recordsOnly=true;enterEditor();numberPicker=false
        }.onFailure { notice="تعذر حفظ الكشف الحالي؛ راجع رقمه قبل الانتقال" }
    }
    fun startNewSheet(requested:String?=null) {
        if(hasPendingInvoice()){notice="أكمل الفاتورة الحالية أولًا";return}
        if(defaultAgent.isBlank()||!isInvoiceDigits(defaultCode)){notice="أكمل بيانات المندوب الافتراضي أولًا";section=8;return}
        runCatching {
            persistCurrentForSwitch()
            val chosen=requested ?: store.nextNumber()
            require(chosen.isNotBlank())
            if(store.findNumber(chosen).isNotEmpty())throw DuplicateCollectionNumberException()
            chosen
        }.onSuccess { chosen ->
            savedIds=store.ids();sheetId=UUID.randomUUID().toString();sheetNumber=chosen;date=LocalDate.now()
            agent=defaultAgent;code=invoiceDigits(defaultCode);invoices.clear()
            customer="";number="";amount="";paid="";reference="";notes="";error="";method=PaymentMethod.CASH
            notice="";editorStartsWithRecords=false;recordsOnly=false;enterEditor();numberPicker=false
        }.onFailure{notice=if(it is DuplicateCollectionNumberException)"رقم الكشف موجود؛ اختر الكشف من القائمة" else "تعذر حفظ الكشف السابق أو اقتراح رقم جديد"}
    }
    fun chooseNewNumber(chosen:String){
        if(chosen.isBlank())return
        runCatching {
            if(store.findNumber(chosen).isNotEmpty())throw DuplicateCollectionNumberException()
            val savedCurrent=if(sheetId in store.ids())store.read(sheetId) else null
            if(savedCurrent==null||savedCurrent.number.isBlank()){
                // Number selection must not discard invoices or an unfinished entry in a new draft.
                sheetNumber=chosen;numberPicker=false;notice=""
            } else startNewSheet(chosen)
        }.onFailure{notice="رقم الكشف موجود بالفعل أو تعذر التحقق منه"}
    }
    if(numberPicker){
        val result=remember(savedIds,syncRevision,deletionRevision,remittanceRevision){runCatching{store.ids().map{store.read(it)}}}
        val matches=result.getOrDefault(emptyList()).filter{numberChoice.isBlank()||collectionNumberKey(it.number).contains(collectionNumberKey(numberChoice))}.sortedByDescending{it.date}
        val exact=result.getOrDefault(emptyList()).filter{collectionNumberKey(it.number)==collectionNumberKey(numberChoice)&&numberChoice.isNotBlank()}
        AlertDialog(onDismissRequest={numberPicker=false},title={Text("اختيار رقم الكشف")},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                OutlinedTextField(numberChoice,{numberChoice=invoiceDigits(it)},label={Text("رقم كشف سابق أو جديد")},singleLine=true,modifier=Modifier.fillMaxWidth(),keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number))
                if(result.isFailure) Text("تعذر قراءة بعض الكشوف؛ لا يمكن التحقق من الرقم",color=MaterialTheme.colorScheme.error)
                else{
                    Text("الكشوف المحفوظة",style=MaterialTheme.typography.labelLarge)
                    Column(Modifier.fillMaxWidth().heightIn(max=240.dp).verticalScroll(rememberScrollState())){
                        matches.forEach{item->
                            TextButton(onClick={openSavedSheet(item.id)},modifier=Modifier.fillMaxWidth()){
                                Text("كشف "+item.number.ifBlank{"بدون رقم"}+" · "+item.date+" · "+item.agentName)
                            }
                        }
                        if(matches.isEmpty())Text("لا توجد كشوف بهذا الرقم",style=MaterialTheme.typography.bodySmall)
                    }
                }
                if(notice.isNotBlank())Text(notice,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
            }
        },confirmButton={
            TextButton(enabled=result.isSuccess&&numberChoice.isNotBlank()&&exact.size<=1,onClick={
                if(exact.size==1)openSavedSheet(exact.first().id) else chooseNewNumber(numberChoice)
            }){Text(if(exact.size==1)"فتح الكشف" else "رقم جديد")}
        },dismissButton={TextButton(onClick={numberPicker=false}){Text("إلغاء")}})
    }
    fun openCollectionEntry(){
        if(defaultAgent.isBlank()||defaultCode.isBlank()){section=8;return}
        editorStartsWithRecords=false;recordsOnly=false;historyCustomer=null;notice="";enterEditor()
    }
    val printable=invoices.isNotEmpty()&&agent.isNotBlank()&&code.isNotBlank()&&sheetNumber.isNotBlank()&&!hasPendingInvoice()
    var showPrintPicker by remember{mutableStateOf(false)}
    if(showPrintPicker){
        var printQuery by remember{mutableStateOf("")}
        val stored=remember(syncRevision){store.ids().map{runCatching{store.read(it)}}}
        val saved=stored.mapNotNull{it.getOrNull()}.filter{it.invoices.isNotEmpty()&&it.agentName.isNotBlank()&&it.agentCode.isNotBlank()}.sortedByDescending{it.date}
        val currentSaved=saved.firstOrNull{it.id==sheet.id}
        val showCurrent=printable&&currentSaved!=sheet
        val matches=saved.filter{item->
            printQuery.isBlank()||CatalogSearch.normalize(item.number+" "+item.agentName+" "+item.date).contains(CatalogSearch.normalize(printQuery.trim()))||
            (isInvoiceDigits(printQuery.trim())&&collectionNumberKey(item.number).contains(collectionNumberKey(printQuery)))
        }
        fun selectPrint(item:CollectionSheet){showPrintPicker=false;requestPrint(item)}
        AlertDialog(onDismissRequest={showPrintPicker=false},title={Text("اختيار الكشف للطباعة")},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                OutlinedTextField(printQuery,{printQuery=it},modifier=Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("رقم الكشف أو التاريخ أو المندوب")},leadingIcon={Icon(painterResource(R.drawable.ht_search),null)})
                if(stored.any{it.isFailure})Text("تعذر قراءة بعض الكشوف المحفوظة",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                Column(Modifier.fillMaxWidth().heightIn(max=320.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    if(showCurrent&&printQuery.isBlank()){
                        Card(onClick={selectPrint(sheet)},modifier=Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.primaryContainer)){
                            Column(Modifier.padding(10.dp)){
                                Text("الكشف الحالي · "+sheet.number,style=MaterialTheme.typography.titleSmall)
                                Text("مسودة غير محفوظة · "+sheet.invoices.size+" فاتورة",style=MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    matches.forEach{item->key(item.id){
                        Card(onClick={selectPrint(item)},modifier=Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
                            Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically){
                                Column(Modifier.weight(1f)){
                                    Text("كشف "+item.number.ifBlank{"بدون رقم"},style=MaterialTheme.typography.titleSmall)
                                    Text(item.date.toString()+" · "+item.agentName+" · "+item.invoices.size+" فاتورة",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(painterResource(R.drawable.ct_print),null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(22.dp))
                            }
                        }
                    }}
                    if(matches.isEmpty()&&!(showCurrent&&printQuery.isBlank()))Text(if(saved.isEmpty()&&printQuery.isBlank())"لا توجد كشوف جاهزة للطباعة بعد" else "لا توجد كشوف مطابقة",style=MaterialTheme.typography.bodyMedium)
                }
            }
        },confirmButton={TextButton(onClick={showPrintPicker=false}){Text("إلغاء")}})
    }
    val selectedPrintSheet=printTarget ?: sheet
    val selectedPrintable=selectedPrintSheet.invoices.isNotEmpty()&&selectedPrintSheet.agentName.isNotBlank()&&selectedPrintSheet.agentCode.isNotBlank()
    val signatureAvailable=remember(signatureRevision,selectedPrintSheet.agentName,selectedPrintSheet.agentCode){
        runCatching{agentSignatureStore.matching(selectedPrintSheet.agentName,selectedPrintSheet.agentCode)!=null}.getOrDefault(false)
    }
    if(showPrintOptions)AlertDialog(onDismissRequest={showPrintOptions=false},title={Text("تصدير وطباعة الكشف")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("كشف "+selectedPrintSheet.number.ifBlank{"بدون رقم"}+" · A4",style=MaterialTheme.typography.titleSmall)
            Text(selectedPrintSheet.date.toString()+" · "+selectedPrintSheet.invoices.size+" فاتورة",style=MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Checkbox(checked=includeInvoicePhotos,onCheckedChange={includeInvoicePhotos=it})
                Text("إرفاق صور الفواتير",Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Checkbox(checked=includeReceipts,onCheckedChange={includeReceipts=it})
                Text("إرفاق إيصالات التحصيل",Modifier.weight(1f))
            }
            if(selectedPrintSheet.remittances.isNotEmpty())Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Checkbox(checked=includeRemitReceipts,onCheckedChange={includeRemitReceipts=it})
                Text("إرفاق وصل التوريد",Modifier.weight(1f))
            }
            if(signatureAvailable)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Checkbox(checked=includeAgentSignature,onCheckedChange={includeAgentSignature=it})
                Text("إرفاق توقيع المندوب",Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Checkbox(checked=closeBlankRows,onCheckedChange={closeBlankRows=it})
                Text("خط تقفيل السطور الفارغة",Modifier.weight(1f))
            }
            Button(enabled=selectedPrintable&&!cloudBusy,onClick={
                showPrintOptions=false
                runCatching{CollectionPrint.start(context,selectedPrintSheet,pdfReceipts(selectedPrintSheet,includeReceipts),pdfRemittanceReceipts(selectedPrintSheet,includeRemitReceipts),manualOutputOptions(selectedPrintSheet))}
                    .onFailure{notice="تعذر تجهيز الكشف للطباعة"}
            },modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("معاينة وطباعة")}
            OutlinedButton(enabled=selectedPrintable&&!cloudBusy,onClick={
                runCatching{
                    exportOutputOptions=manualOutputOptions(selectedPrintSheet)
                    exportSheet=selectedPrintSheet;exportIncludeReceipts=includeReceipts;exportIncludeRemitReceipts=includeRemitReceipts;showPrintOptions=false
                    export.launch(CashPdfExportPolicy.fileName(selectedPrintSheet.number,selectedPrintSheet.date.toString()))
                }.onFailure{exportSheet=null;exportOutputOptions=CollectionOutputOptions();notice="تعذر فتح مكان حفظ PDF"}
            },modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("حفظ PDF على الجهاز")}
            OutlinedButton(enabled=selectedPrintable&&!cloudBusy,onClick={
                runCatching{startImageExport(selectedPrintSheet,includeReceipts,includeRemitReceipts,manualOutputOptions(selectedPrintSheet))}
                    .onFailure{notice="تعذر بدء حفظ الصور"}
            },modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("معاينة وحفظ صور PNG")}
            OutlinedButton(enabled=selectedPrintable&&!cloudBusy&&googleAccount!=null,onClick={
                runCatching{startDrivePdf(selectedPrintSheet,includeReceipts,includeRemitReceipts,manualOutputOptions(selectedPrintSheet))}
                    .onFailure{notice="تعذر بدء رفع PDF"}
            },modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("رفع PDF إلى Google Drive")}
            Text(if(googleAccount==null)"سجّل الدخول بحساب Google من الحساب الشخصي لتفعيل الرفع."
                 else "يُحفظ PDF منفصلًا في مجلد CashTracker PDF على "+googleAccount.email+". لن يُستبدل كشف سابق.",
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(googleAccount!=null)Text("ملف PDF غير مشفر بكلمة مرور، ويحتوي على البيانات التي اخترتها فقط.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }},
        confirmButton={TextButton(onClick={showPrintOptions=false}){Text("إلغاء")}})
    var confirmDraftBack by remember{mutableStateOf(false)}
    fun leaveEditor(){
        if(restored.isFailure){notice="تعذر قراءة المسودة الحالية؛ لم يتم تعديلها";return}
        runCatching{draftStore.save(draft)}.onSuccess{
            section=CashNavigationPolicy.backSection(0,false,editorReturn)
        }.onFailure{notice="تعذر حفظ المسودة؛ لم يتم إغلاق الكشف"}
    }
    fun goBack(){
        if(cloudBusy)return
        if(section==0){
            val changed=hasPendingInvoice()||if(sheetId in savedIds)runCatching{store.read(sheetId)!=sheet}.getOrDefault(true) else invoices.isNotEmpty()
            if(changed)confirmDraftBack=true else leaveEditor()
            return
        }
        val customerHistory=section==4&&historyCustomer!=null
        if(customerHistory)historyCustomer=null
        section=CashNavigationPolicy.backSection(section,customerHistory,editorReturn)
    }
    if(confirmDraftBack)AlertDialog(
        onDismissRequest={confirmDraftBack=false},title={Text("الكشف لم يُحفظ نهائيًا")},
        text={Text("يمكنك الرجوع مع الاحتفاظ بالمسودة الحالية، أو متابعة التعديل ثم حفظ الكشف.")},
        confirmButton={
            if(!hasPendingInvoice()&&invoices.isNotEmpty())TextButton(onClick={confirmDraftBack=false;saveCurrentSheet()}){Text("حفظ الكشف")}
            else TextButton(onClick={confirmDraftBack=false;leaveEditor()}){Text("رجوع مع حفظ المسودة")}
        },
        dismissButton={Row{
            if(!hasPendingInvoice()&&invoices.isNotEmpty())TextButton(onClick={confirmDraftBack=false;leaveEditor()}){Text("حفظ كمسودة")}
            TextButton(onClick={confirmDraftBack=false}){Text("متابعة التعديل")}
        }})
    BackHandler(enabled=section!=3 || cloudBusy,onBack=::goBack)
    val subpage=when(section){
        0->"كشف تحصيل نقدية" to ""
        2->"النسخ الاحتياطي" to "حماية واستعادة بيانات التحصيل"
        4->historyCustomer?.let{it.name to "سجل العميل في الكشوف المحفوظة"}?:("العملاء" to "دليل العملاء المسجلين")
        6->"حول التطبيق" to ""
        8->"بيانات المندوب" to "تُستخدم تلقائيًا عند فتح كشف جديد"
        9->"التحديثات" to "إدارة إصدارات CashTracker"
        10->"الإشعارات" to "التحديثات والأخبار المستلمة"
        11->"الحساب الشخصي" to "حساب Google مستقل عن بيانات المندوب"
        12->"التخزين والمزامنة" to "تعمل سجلات التحصيل دون إنترنت"
        13->"المبيعات اليومية" to "تسجيل إجمالي كميات الأصناف"
        14->"الترخيص والتفعيل" to ""
        else->null
    }
    val keyboardVisible=WindowInsets.ime.getBottom(LocalDensity.current)>0
    val showAddFab=!cloudBusy&&!keyboardVisible&&section in listOf(1,3,4,5,7)&&historyCustomer==null
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        val workingTitle=when(section){
            0->if(recordsOnly)"تفاصيل الكشف" else "إضافة تحصيل"
            1->"الكشوف"
            5->"الإعدادات"
            7->"التقارير"
            13->"المبيعات اليومية"
            else->if(CashNavigationPolicy.isSubpage(section,historyCustomer!=null))subpage?.first else null
        }
        if(workingTitle!=null)CashWorkspaceHeader(workingTitle,::goBack,!cloudBusy)
        else CompactCashHeader(defaultAgent.ifBlank { googleAccount?.let{it.name.ifBlank{it.email}} ?: "الحساب" }, toggleAppearance, {if(!cloudBusy)section=11})
        if(section==3)CashBulletinBanner(foreground)
        if((cloudBusy&&drivePdfRequest!=null)||imagePreparing){
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(if(imagePreparing)"جارٍ تجهيز صور الكشف…" else "جارٍ حفظ PDF على Google Drive…",modifier=Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=4.dp),style=MaterialTheme.typography.bodySmall)
        }
        Box(Modifier.weight(1f).fillMaxWidth()){
        var postUpdateShowing by remember{mutableStateOf(false)}
        CashPostUpdatePopup(eligible=foreground&&section==3&&!cloudBusy&&!showPrintPicker&&!showPrintOptions&&remitTarget==null&&remitHistory==null&&!keyboardVisible&&!updateSession.visible&&incoming==null,onVisibility={postUpdateShowing=it})
        CashNoticePopup(
            eligible=!postUpdateShowing&&foreground&&section in listOf(1,3,4,5,7,13)&&historyCustomer==null&&!cloudBusy&&!keyboardVisible&&!showPrintPicker&&!showPrintOptions&&remitTarget==null&&remitHistory==null&&!updateSession.visible&&incoming==null,
            onOpenInbox={section=10},
            onOpenUpdate={code->section=9;updateSession.check(true,code)}
        )
        if(section==13){
            CashDailySalesScreen(defaultAgent,defaultCode,syncRevision,{notice=it})
            if(notice.isNotBlank()){
                Snackbar(Modifier.align(Alignment.BottomCenter).padding(start=10.dp,end=10.dp,bottom=54.dp),action={TextButton(onClick={notice=""}){Text("إغلاق")}}){Text(notice)}
                LaunchedEffect(notice){val old=notice;kotlinx.coroutines.delay(4500L);if(notice==old)notice=""}
            }
        }else key(section) {
        val contentScroll=rememberScrollState()
        LaunchedEffect(section,recordsOnly){if(section==0)contentScroll.scrollTo(0)}
        val contentScope=rememberCoroutineScope()
        Column(Modifier.fillMaxSize().verticalScroll(contentScroll).wrapContentWidth(Alignment.CenterHorizontally).widthIn(max=760.dp).fillMaxWidth().padding(start=if(section in listOf(0,1))10.dp else 16.dp,end=if(section in listOf(0,1))10.dp else 16.dp,top=if(section in listOf(0,1))4.dp else 12.dp,bottom=if(showAddFab)64.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(if(section in listOf(0,1))5.dp else 8.dp)) {
        if(section == 3) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Column(Modifier.weight(1f)){
                    Text(if(defaultAgent.isNotBlank())"مرحبًا، "+defaultAgent else "مرحبًا بك",style=MaterialTheme.typography.titleLarge)
                    Text("متابعة التحصيل والتوريد",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(LocalDate.now().toString(),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val pagerSheets=remember(savedIds,syncRevision,deletionRevision,remittanceRevision){savedIds.mapNotNull{runCatching{store.read(it)}.getOrNull()}}
            CashCurrentCollectionPager(sheet,pagerSheets,::openRemittance)
            CashHomeActions(onAdd={openCollectionEntry()},onPrint={showPrintPicker=true})
            CashDailySalesHomeCard(defaultAgent,defaultCode,syncRevision,enabled=!cloudBusy,onOpen={notice="";section=13})
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                SectionTitle("آخر الكشوف",Modifier.weight(1f))
                TextButton(onClick={section=1}){Text("عرض الكل")}
            }
            val latest=remember(savedIds,syncRevision,deletionRevision,remittanceRevision){savedIds.map{runCatching{store.read(it)}}}
            if(latest.any{it.isFailure})Text("تعذر قراءة بعض الكشوف",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
            val recent=latest.mapNotNull{it.getOrNull()}.sortedByDescending{it.date}.take(3)
            if(recent.isEmpty())CashEmptyState("مفيش كشوف محفوظة بعد","سجل أول تحصيل علشان يظهر هنا.")
            else recent.forEach{saved->key(saved.id){CashSavedSheetCard(saved,remit={openRemittance(saved)},history={remitHistory=saved.id}){openSavedSheet(saved.id)}}}
        }
        if(section == 4) {
            val selected=historyCustomer
            if(selected!=null){
                val read=remember(savedIds,selected.id,syncRevision,deletionRevision,remittanceRevision){runCatching{savedIds.map{store.read(it)}}}
                if(read.isFailure) Text("تعذر قراءة بعض الكشوف؛ لا يمكن عرض إجمالي موثوق.",color=MaterialTheme.colorScheme.error)
                else {
                    val rows=read.getOrThrow().flatMap{saved->saved.invoices.filter{it.customer.id==selected.id}.map{saved to it}}.sortedByDescending{it.first.date}
                    val total=rows.fold(BigDecimal.ZERO){a,r->a+r.second.amount}
                    val collected=rows.fold(BigDecimal.ZERO){a,r->a+r.second.paid}
                    SummaryTiles("قيمة الفواتير" to total.toPlainString(),"التحصيل" to collected.toPlainString(),"المتبقي" to (total-collected).toPlainString(),"الفواتير" to rows.size.toString())
                    rows.forEach{(saved,inv)->FormGroup("فاتورة "+inv.number){DetailLine("الكشف",saved.number);DetailLine("التاريخ",saved.date.toString());DetailLine("التحصيل",inv.paid.toPlainString());DetailLine("الحالة",inv.statusArabic)}}
                    if(rows.isEmpty()) Text("لا توجد فواتير محفوظة لهذا العميل")
                }
                Button(onClick={if(customer.isNotBlank() && customer!=selected.name && (number.isNotBlank()||amount.isNotBlank()||paid.isNotBlank()||notes.isNotBlank()||reference.isNotBlank())) { notice="أكمل الفاتورة الحالية أولاً" } else { customer=selected.name;historyCustomer=null;enterEditor() }},modifier=Modifier.fillMaxWidth()){Text("إضافة فاتورة للعميل")}
            }else{
                var addingCustomer by remember{mutableStateOf(false)}
                var customerToDelete by remember{mutableStateOf<Customer?>(null)}
                customerToDelete?.let{target->AlertDialog(onDismissRequest={customerToDelete=null},title={Text("حذف العميل من الدليل؟")},text={Text("إزالة «"+target.name+"» من قائمة العملاء والاختيار فقط. لن تُحذف أو تتغير أي فاتورة أو مبلغ تحصيل أو رصيد سابق.")},
                    confirmButton={TextButton(onClick={
                        runCatching{customerStore.removeFromCatalog(target.id)}.onSuccess{
                            customers=customerStore.read()
                            if(customer==target.name&&number.isBlank()&&amount.isBlank()&&paid.isBlank()&&notes.isBlank()&&reference.isBlank())customer=""
                            customerToDelete=null;notice="تم حذف العميل من الدليل فقط"
                        }.onFailure{notice="تعذر إكمال الحذف من الدليل"}
                    }){Text("حذف",color=MaterialTheme.colorScheme.error)}},dismissButton={TextButton(onClick={customerToDelete=null}){Text("إلغاء")}})}
                var newCustomer by remember{mutableStateOf("")}
                Button(onClick={newCustomer="";addingCustomer=true},modifier=Modifier.fillMaxWidth().heightIn(min=46.dp),shape=RoundedCornerShape(12.dp)){
                    Icon(painterResource(R.drawable.ht_add),null,Modifier.size(20.dp));Spacer(Modifier.width(6.dp));Text("إضافة عميل")
                }
                if(addingCustomer)AlertDialog(onDismissRequest={addingCustomer=false},title={Text("إضافة عميل")},
                    text={OutlinedTextField(newCustomer,{newCustomer=it},label={Text("اسم العميل")},singleLine=true,modifier=Modifier.fillMaxWidth())},
                    confirmButton={TextButton(enabled=newCustomer.isNotBlank(),onClick={
                        runCatching{customerStore.add(newCustomer)}.onSuccess{customers=customerStore.read();addingCustomer=false;notice="تم اختيار أو إضافة العميل"}.onFailure{notice="تعذر إضافة العميل"}
                    }){Text("حفظ")}},dismissButton={TextButton(onClick={addingCustomer=false}){Text("إلغاء")}})
                var query by remember { mutableStateOf("") }
                OutlinedTextField(query,{query=it},placeholder={Text("بحث عن عميل")},modifier=Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(16.dp),leadingIcon={Icon(painterResource(R.drawable.ht_search),null)})
                val matches=if(query.isBlank())customers else (customers.filter{it.code.isNotBlank()&&it.code.contains(query.trim(),ignoreCase=true)}+CatalogSearch.matches(customers,query)).distinctBy{it.id}
                SectionTitle("العملاء ("+matches.size+")")
                if(matches.isEmpty()) CashEmptyState(if(customers.isEmpty())"لا يوجد عملاء بعد" else "لا يوجد عملاء مطابقون","يمكن إضافة عميل عند تسجيل فاتورة.",R.drawable.ht_people)
                matches.forEach{item->key(item.id){
                    Card(onClick={historyCustomer=item},modifier=Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
                        Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            CashIconTile(R.drawable.ht_people)
                            Column(Modifier.weight(1f)){Text(item.name,style=MaterialTheme.typography.titleMedium);if(item.code.isNotBlank())Text(item.code,style=MaterialTheme.typography.bodySmall)}
                            TextButton(onClick={customerToDelete=item},contentPadding=PaddingValues(horizontal=4.dp)){Text("حذف",color=MaterialTheme.colorScheme.error)}
                            Text("‹")
                        }
                    }
                }}
            }
        }
        if(section == 5) {
            CashAgentProfileCard(defaultAgent,defaultCode){section=8}
            SettingsGroup("إدارة البيانات"){
                SettingsRow("دليل العملاء",R.drawable.ht_people){historyCustomer=null;section=4}
            }
            SettingsGroup("الحساب والتخزين"){
                SettingsRow(if(googleAccount==null)"تسجيل الدخول / الحساب" else "حساب Google",R.drawable.ht_person){section=11}
                CashDivider()
                SettingsRow("الترخيص والتفعيل",R.drawable.ht_info){section=14}
                CashDivider()
                SettingsRow("التخزين والمزامنة",R.drawable.ht_storage){section=12}
                CashDivider()
                SettingsRow("النسخ الاحتياطي والاستعادة",R.drawable.ht_box){section=2}
            }
            SettingsGroup("التطبيق"){
                SettingsRow("المظهر الفاتح والداكن",R.drawable.nav_settings){toggleAppearance()}
                CashDivider()
                SettingsRow("التحديثات",R.drawable.nav_reports){section=9}
                CashDivider()
                SettingsRow("الإشعارات",R.drawable.ct_notification){section=10}
                CashDivider()
                SettingsRow("حول التطبيق",R.drawable.ht_info){section=6}
            }
        }
        if(section == 11){CashAccountPanel(activity,{accountRevision++;onAccountChanged()},{section=12})}
        if(section == 12){CashStoragePanel(activity,{section=11})}
        if(section == 14){CashLicenseSettingsPanel(activity)}
        if(section == 9){CashUpdatesScreen(updateSession)}
        if(section == 10){CashInboxScreen(updateSession)}
        if(section == 8){
            var profileName by remember { mutableStateOf(defaultAgent) }
            var profileCode by remember { mutableStateOf(defaultCode) }
            val profileCodeFocus=remember{FocusRequester()};val nextProfileCode:()->Unit={profileCodeFocus.requestFocus()}
            FormGroup("الملف التعريفي"){
                OutlinedTextField(profileName,{profileName=it},label={Text("اسم المندوب")},modifier=Modifier.fillMaxWidth().cashEnter(nextProfileCode),singleLine=true,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next),keyboardActions=cashKeyboardActions(nextProfileCode))
                OutlinedTextField(profileCode,{profileCode=invoiceDigits(it)},label={Text("كود المندوب")},modifier=Modifier.fillMaxWidth().focusRequester(profileCodeFocus).cashEnter(finishInput),singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done),keyboardActions=cashKeyboardActions(finishInput))
                Text("لن يؤدي تغيير المندوب الافتراضي إلى تعديل أي كشف محفوظ.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val signatureMatchesSavedProfile=profileName.trim()==defaultAgent.trim()&&invoiceDigits(profileCode)==defaultCode&&defaultAgent.isNotBlank()&&defaultCode.isNotBlank()
            val signatureBytes=remember(signatureRevision,defaultAgent,defaultCode){runCatching{agentSignatureStore.matching(defaultAgent,defaultCode)}.getOrNull()}
            val signatureBitmap=remember(signatureBytes){signatureBytes?.let{android.graphics.BitmapFactory.decodeByteArray(it,0,it.size)}}
            DisposableEffect(signatureBitmap){onDispose{signatureBitmap?.recycle()}}
            var removeSignatureConfirm by remember{mutableStateOf(false)}
            if(removeSignatureConfirm)AlertDialog(onDismissRequest={removeSignatureConfirm=false},title={Text("حذف التوقيع الشخصي؟")},text={Text("لن يتم إرفاق التوقيع في الكشوف الجديدة بعد الحذف. لن تتغير الملفات المصدرة سابقًا.")},
                confirmButton={TextButton(onClick={removeSignatureConfirm=false;runCatching{agentSignatureStore.clear(defaultAgent,defaultCode)}.onSuccess{signatureRevision++;notice="تم حذف التوقيع الشخصي"}.onFailure{notice="تعذر حذف التوقيع"}}){Text("حذف",color=MaterialTheme.colorScheme.error)}},
                dismissButton={TextButton(onClick={removeSignatureConfirm=false}){Text("إلغاء")}})
            FormGroup("التوقيع الشخصي"){
                if(signatureBitmap!=null){
                    Surface(color=Color.White,shape=RoundedCornerShape(12.dp),border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
                        Image(signatureBitmap.asImageBitmap(),contentDescription="معاينة التوقيع الشخصي",modifier=Modifier.fillMaxWidth().height(86.dp).padding(8.dp),contentScale=ContentScale.Fit)
                    }
                }else Text("لم تتم إضافة صورة توقيع بعد",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Text("صورة التوقيع محفوظة على هذا الجهاز فقط، وترتبط باسم وكود المندوب.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(!signatureMatchesSavedProfile)Text("احفظ بيانات المندوب أولًا لإضافة توقيعه الشخصي.",style=MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton(enabled=signatureMatchesSavedProfile&&!signatureBusy,onClick={
                        signatureOwnerName=defaultAgent.trim();signatureOwnerCode=defaultCode.trim()
                        runCatching{choosePersonalSignature.launch(arrayOf("image/png","image/jpeg","image/webp"))}.onFailure{signatureOwnerName=null;signatureOwnerCode=null;notice="تعذر فتح الصور"}
                    },modifier=Modifier.weight(1f)){Text(if(signatureBitmap!=null)"تغيير الصورة" else "اختيار صورة")}
                    if(signatureBitmap!=null)TextButton(enabled=signatureMatchesSavedProfile&&!signatureBusy,onClick={removeSignatureConfirm=true}){Text("حذف التوقيع",color=MaterialTheme.colorScheme.error)}
                }
                if(signatureBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Button(enabled=profileName.isNotBlank()&&isInvoiceDigits(profileCode)&&!signatureBusy,onClick={
                runCatching {
                    val name=profileName.trim()
                    val value=invoiceDigits(profileCode)
                    require(agentPrefs.edit().putString("name",name).putString("code",value).commit())
                    defaultAgent=name;defaultCode=value
                    if(invoices.isEmpty()&&sheetId !in savedIds&&customer.isBlank()&&number.isBlank()&&amount.isBlank()&&paid.isBlank()&&notes.isBlank()&&reference.isBlank()){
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
            CashReports(savedIds,store,revision=syncRevision+deletionRevision+remittanceRevision,onOpen={id->openSavedSheet(id)},onRemit=::openRemittance,onHistory={remitHistory=it.id})
        }
        if(section == 0) {
        var showSheetAgent by remember(sheetId){mutableStateOf(agent.isBlank()||!validSheetAgentCode())}
        Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
            Column(Modifier.padding(horizontal=10.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text(agent.ifBlank{"المندوب غير محدد"} + (if(code.isNotBlank()) " · "+code else ""),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,maxLines=2)
                    TextButton(onClick={showSheetAgent=!showSheetAgent},contentPadding=PaddingValues(horizontal=8.dp,vertical=0.dp)){Text(if(showSheetAgent)"إخفاء" else "تعديل",style=MaterialTheme.typography.labelMedium)}
                }
                if(showSheetAgent){
                    val sheetCodeFocus=remember{FocusRequester()};val nextSheetCode:()->Unit={sheetCodeFocus.requestFocus()}
                    OutlinedTextField(agent,{agent=it},label={Text("اسم المندوب")},modifier=Modifier.fillMaxWidth().cashEnter(nextSheetCode),singleLine=true,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next),keyboardActions=cashKeyboardActions(nextSheetCode))
                    OutlinedTextField(code,{code=invoiceDigits(it)},label={Text("كود المندوب")},modifier=Modifier.fillMaxWidth().focusRequester(sheetCodeFocus).cashEnter(finishInput),singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done),keyboardActions=cashKeyboardActions(finishInput))
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                    OutlinedButton(onClick={numberChoice="";notice="";numberPicker=true},modifier=Modifier.weight(1f).heightIn(min=48.dp),shape=RoundedCornerShape(12.dp),contentPadding=PaddingValues(horizontal=8.dp,vertical=4.dp)){
                        Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.weight(1f)){
                            Text("رقم الكشف",style=MaterialTheme.typography.labelSmall)
                            Text(sheetNumber.ifBlank{"اختيار"},style=MaterialTheme.typography.titleSmall)
                        }
                        Text("▾")
                    }
                    DateField("التاريخ",date.toString(),{date=LocalDate.parse(it)},true,Modifier.weight(1f))
                }
            }
        }
        if(recordsOnly){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text("كشف "+sheetNumber,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                if(invoices.isNotEmpty()||sheetId in savedIds){
                    var sheetMenu by remember{mutableStateOf(false)}
                    Box{
                        TextButton(onClick={sheetMenu=true},contentPadding=PaddingValues(4.dp)){Text("⋮",style=MaterialTheme.typography.titleLarge)}
                        DropdownMenu(expanded=sheetMenu,onDismissRequest={sheetMenu=false}){
                            DropdownMenuItem(text={Text("حذف الكشف نهائيًا",color=MaterialTheme.colorScheme.error)},onClick={sheetMenu=false;deleteStep=1;deleteSheet=sheet})
                        }
                    }
                }
            }
            CashLedgerSummary("ملخص الكشف",sheet.total,sheet.paid,invoices.size,remittance=sheet)
            if(sheetId in savedIds&&(sheet.remittances.isNotEmpty()||sheet.pendingRemittance.signum()>0)){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    if(sheet.remittances.isNotEmpty())OutlinedButton(onClick={remitHistory=sheetId},modifier=Modifier.weight(1f),shape=RoundedCornerShape(8.dp),contentPadding=PaddingValues(5.dp)){Text("وصولات التوريد ("+sheet.remittances.size+")")}
                    if(sheet.pendingRemittance.signum()>0)Button(onClick={openRemittance(sheet)},modifier=Modifier.weight(1f),shape=RoundedCornerShape(8.dp),contentPadding=PaddingValues(5.dp)){Text("توريد الكشف")}
                }
            }
        }
        if(!recordsOnly) Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text("بيانات الفاتورة",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=4.dp))
        val invoiceFocus=remember{FocusRequester()};val amountFocus=remember{FocusRequester()};val paidFocus=remember{FocusRequester()};val notesFocus=remember{FocusRequester()}
        var showNotes by remember(sheetId){mutableStateOf(notes.isNotBlank())}
        val nextInvoice:()->Unit={invoiceFocus.requestFocus()};val nextAmount:()->Unit={amountFocus.requestFocus()};val nextPaid:()->Unit={paidFocus.requestFocus()}
        val nextNotes:()->Unit={if(showNotes)notesFocus.requestFocus() else finishInput()}
        val nextAfterPaid:()->Unit={nextNotes()}
        SmartCashCustomerField(customers, customer, { customer = it }, onNext=nextInvoice,onAdd = { name ->
            runCatching { customerStore.add(name) }.onSuccess { saved ->
                customers = customerStore.read()
                customer = saved.name
            }.onFailure { error = "تعذر إضافة العميل، راجع الاسم" }.getOrNull()
        })
        OutlinedTextField(number, { number = invoiceDigits(it) }, label = { Text("رقم الفاتورة") }, modifier = Modifier.fillMaxWidth().testTag("collect-invoice").focusRequester(invoiceFocus).cashEnter(nextAmount),singleLine=true,shape=RoundedCornerShape(12.dp),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Next),keyboardActions=cashKeyboardActions(nextAmount))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(amount, { amount = it }, label = { Text("قيمة الفاتورة") }, modifier = Modifier.weight(1f).testTag("collect-amount").focusRequester(amountFocus).cashEnter(nextPaid), keyboardOptions = KeyboardOptions(keyboardType=KeyboardType.Decimal,imeAction=ImeAction.Next),keyboardActions=cashKeyboardActions(nextPaid), singleLine = true)
        OutlinedTextField(paid, { paid = it }, label = { Text("تم التحصيل") }, modifier = Modifier.weight(1f).testTag("collect-paid").focusRequester(paidFocus).cashEnter(nextAfterPaid), keyboardOptions = KeyboardOptions(keyboardType=KeyboardType.Decimal,imeAction=if(showNotes)ImeAction.Next else ImeAction.Done),keyboardActions=cashKeyboardActions(nextAfterPaid), singleLine = true)
        }
        val pendingValue=amount.toBigDecimalOrNull()
        val pendingPaid=if(paid.isBlank())BigDecimal.ZERO else paid.toBigDecimalOrNull()
        if(pendingValue!=null&&pendingPaid!=null)Surface(shape=RoundedCornerShape(10.dp),color=MaterialTheme.colorScheme.primaryContainer){
            Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically){
                Text("حالة التحصيل",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                Text(paymentStatusText(pendingValue,pendingPaid),style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        Text("إضافات اختيارية",style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold)
        Surface(onClick={showNotes=!showNotes},shape=RoundedCornerShape(8.dp),border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant),color=MaterialTheme.colorScheme.surface){
            Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically){
                Text("ملاحظات",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                Text(if(showNotes)"−" else "+",color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.titleLarge)
            }
        }
        if(showNotes)OutlinedTextField(notes,{notes=it},label={Text("الملاحظات")},modifier=Modifier.fillMaxWidth().focusRequester(notesFocus).cashEnter(finishInput),minLines=1,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),keyboardActions=cashKeyboardActions(finishInput))
        val pendingPhotos=remember(sheetId,invoicePhotoRevision){pendingPhotoStore.list(sheetId)}
        Surface(shape=RoundedCornerShape(8.dp),border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant),color=MaterialTheme.colorScheme.surface){
            Row(Modifier.fillMaxWidth().padding(5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                Text("صورة الفاتورة"+if(pendingPhotos.isNotEmpty())" ("+pendingPhotos.size+")" else "",Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
                OutlinedButton(onClick={finishInput();addInvoicePhoto(sheetId,false,true)},enabled=photoReady,contentPadding=PaddingValues(5.dp),shape=RoundedCornerShape(7.dp)){Text("اختيار صورة",style=MaterialTheme.typography.labelSmall)}
                OutlinedButton(onClick={finishInput();addInvoicePhoto(sheetId,true,true)},enabled=photoReady,contentPadding=PaddingValues(5.dp),shape=RoundedCornerShape(7.dp)){Text("تصوير",style=MaterialTheme.typography.labelSmall)}
            }
        }
        pendingPhotos.forEachIndexed{index,file->
            InvoicePhotoAttachmentRow(file,index,onOpen={photoViewer=PhotoOwner(sheetId,file,true)},onDelete={pendingInvoicePhotoDelete=Triple(sheetId,file,true)})
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
        if(recordsOnly){
        var invoiceSearch by remember(sheetId){mutableStateOf("")}
        var expandedInvoice by remember(sheetId){mutableStateOf<String?>(null)}
        Text("الفواتير المسجلة ("+invoices.size+")",style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
        if(invoices.isNotEmpty())CashCompactRecordsSearch(invoiceSearch,{invoiceSearch=it},"بحث في الفواتير")
        if(invoices.isEmpty())CashEmptyState("مفيش فواتير مسجلة","أضف فاتورة من النموذج بالأعلى.")
        val invoiceRows=invoices.filter{invoiceSearch.isBlank()||CatalogSearch.normalize(it.customer.name).contains(CatalogSearch.normalize(invoiceSearch))||it.number.contains(invoiceSearch.trim(),true)}
        if(invoiceRows.isEmpty()&&invoices.isNotEmpty())Text("لا توجد فواتير مطابقة",style=MaterialTheme.typography.bodySmall)
        invoiceRows.forEach { invoice -> key(invoice.id) {
            val expanded=expandedInvoice==invoice.id
            val invoicePhotos=remember(invoice.id,invoicePhotoRevision){invoicePhotoStore.list(invoice.id)}
            Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
                Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){
                            Text(invoice.customer.name,style=MaterialTheme.typography.titleMedium)
                            Text("فاتورة "+invoice.number+" · "+invoice.statusArabic,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick={editInvoice=invoice}){Text("تعديل")}
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                        CompactCashMetric("القيمة",cashMoney(invoice.amount),Modifier.weight(1f))
                        CompactCashMetric("التحصيل",cashMoney(invoice.paid),Modifier.weight(1f),MaterialTheme.colorScheme.primary)
                        CompactCashMetric("المتبقي",cashMoney(invoice.amount-invoice.paid),Modifier.weight(1f))
                    }
                    TextButton(onClick={expandedInvoice=if(expanded)null else invoice.id},contentPadding=PaddingValues(horizontal=4.dp,vertical=2.dp)){Text(if(expanded)"إخفاء التفاصيل" else "عرض الدفعات والمرفقات والتفاصيل"+if(invoicePhotos.isNotEmpty())" ("+invoicePhotos.size+")" else "",style=MaterialTheme.typography.labelMedium)}
                    if(expanded){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        TextButton(onClick={addInvoicePhoto(invoice.id,false)},enabled=photoReady){Text("إرفاق صورة فاتورة")}
                        TextButton(onClick={addInvoicePhoto(invoice.id,true)},enabled=photoReady){Text("تصوير")}
                    }
                    if(invoicePhotos.isNotEmpty()){
                        SectionTitle("صور الفاتورة")
                        invoicePhotos.forEachIndexed{index,file->
                            InvoicePhotoAttachmentRow(file,index,onOpen={photoViewer=PhotoOwner(invoice.id,file,false)},onDelete={pendingInvoicePhotoDelete=Triple(invoice.id,file,false)})
                        }
                        CashDivider()
                    }
                    DetailLine("الحالة",invoice.statusArabic)
                    if(invoice.notes.isNotBlank())DetailLine("الملاحظات",invoice.notes)
                    CashDivider()
                    invoice.payments.forEach { p -> Text(p.amount.toPlainString() + " — " + when(p.method) { PaymentMethod.CASH -> "نقدي"; PaymentMethod.FAWRY -> "فوري"; PaymentMethod.OTHER -> "أخرى" } + " " + p.reference) }
                    invoice.payments.forEach { p -> Row { TextButton(onClick = { editPayment = invoice.id to p }) { Text("تعديل دفعة " + p.amount.toPlainString()) }; TextButton(onClick = { pendingDelete = invoice.id to p.id }) { Text("حذف التحصيل نهائيًا",color=MaterialTheme.colorScheme.error) } } }
                    TextButton(onClick = { additionalPayment = invoice.id }) { Text("إضافة تحصيل") }
                    invoice.payments.filter { it.method == PaymentMethod.FAWRY }.forEach { payment ->
                        val receipts = remember(payment.id, receiptRevision) { receiptStore.list(payment.id) }
                        Text("إيصالات التحصيل: " + receipts.size)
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
                    TextButton(onClick = { pendingDelete = invoice.id to null }) { Text("حذف الفاتورة",color=MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }}
        }
        }
        if(section == 1) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                Row(Modifier.weight(1f).heightIn(min=40.dp)){
                    listOf("التحصيل","التوريدات").forEachIndexed{i,label->
                        Column(Modifier.weight(1f).clickable(role=Role.Tab){recordsTab=i},horizontalAlignment=Alignment.CenterHorizontally){
                            Box(Modifier.fillMaxWidth().height(38.dp),contentAlignment=Alignment.Center){Text(label,fontWeight=if(recordsTab==i)FontWeight.Bold else FontWeight.Normal,color=if(recordsTab==i)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.labelMedium,maxLines=1)}
                            Box(Modifier.fillMaxWidth().height(2.dp).background(if(recordsTab==i)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
                        }
                    }
                }
                if(recordsTab==0)Button(onClick={startNewSheet()},modifier=Modifier.heightIn(min=40.dp),shape=RoundedCornerShape(8.dp),contentPadding=PaddingValues(horizontal=8.dp,vertical=4.dp)){
                    Icon(painterResource(R.drawable.ht_add),null,Modifier.size(16.dp));Spacer(Modifier.width(3.dp));Text("كشف جديد",style=MaterialTheme.typography.labelMedium)
                }
            }
        }
        if(section == 2) {
            var localBackups by remember{mutableStateOf(CashLocalBackups.list(context))}
            val localScope=rememberCoroutineScope()
            var localBackupBusy by remember{mutableStateOf(false)}
            FormGroup("حماية النسخ الاحتياطية"){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text("تشفير بكلمة مرور (اختياري)",modifier=Modifier.weight(1f))
                    Switch(checked=backupEncrypt,enabled=!cloudBusy,onCheckedChange={ backupEncrypt=it;if(!it)backupPassword="" })
                }
                if(backupEncrypt){
                    OutlinedTextField(backupPassword,{backupPassword=it},label={Text("كلمة المرور (8 أحرف على الأقل)")},visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation(),singleLine=true,enabled=!cloudBusy,modifier=Modifier.fillMaxWidth())
                    Text("احتفظ بكلمة المرور؛ لا يمكن استعادة النسخة المشفرة بدونها.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }else Text("النسخ الجديدة غير مشفرة بكلمة مرور. احتفظ بها في مكان خاص ولا تشاركها؛ يمكن قراءة بياناتها بدون كلمة مرور.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Text("النسخ القديمة المشفرة ستطلب كلمة مرورها تلقائيًا عند الاستعادة.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FormGroup("النسخ المحلي"){
                OutlinedButton(enabled=(!backupEncrypt||backupPassword.length>=8)&&!cloudBusy,onClick={backup.launch("CashTracker-backup-"+LocalDate.now()+(if(backupEncrypt) ".ctbackup" else ".zip"))},modifier=Modifier.fillMaxWidth()){Text("تصدير نسخة احتياطية")}
                OutlinedButton(enabled=!cloudBusy,onClick={restoreBackup.launch(arrayOf("*/*"))},modifier=Modifier.fillMaxWidth()){Text("استعادة نسخة احتياطية")}
            }
            FormGroup("النسخ اليومية الخاصة"){
                Button(enabled=!localBackupBusy&&!cloudBusy,onClick={localBackupBusy=true;localScope.launch{try{kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){CashLocalBackups.create(context)};localBackups=CashLocalBackups.list(context);notice="تم إنشاء نسخة محلية"}catch(_:Exception){notice="تعذر حفظ النسخة"}finally{localBackupBusy=false}}},modifier=Modifier.fillMaxWidth()){Text("إنشاء نسخة داخل التطبيق")}
                localBackups.forEach{file->
                    var confirmRestore by remember(file){mutableStateOf(false)}
                    DetailLine("نسخة محلية",java.text.DateFormat.getDateTimeInstance().format(java.util.Date(file.lastModified())))
                    TextButton(enabled=!localBackupBusy&&!cloudBusy,onClick={confirmRestore=true}){Text("استعادة (دون استبدال بيانات متعارضة)")}
                    if(confirmRestore)AlertDialog(onDismissRequest={confirmRestore=false},title={Text("استعادة النسخة المحلية؟")},text={Text("لن تُستبدل بيانات مختلفة تلقائيًا.")},confirmButton={TextButton(onClick={confirmRestore=false;localBackupBusy=true;localScope.launch{try{kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){file.inputStream().use{BackupRestore.restore(context,it,trustedLegacy=true)}};activity.recreate()}catch(_:Exception){notice="تعذرت الاستعادة بسبب اختلاف البيانات"}finally{localBackupBusy=false}}}){Text("استعادة")}},dismissButton={TextButton(onClick={confirmRestore=false}){Text("إلغاء")}})
                }
            }
            FormGroup("Google Drive"){
                DetailLine("الحساب",googleAccount?.email ?: "غير مسجل")
                if(googleAccount==null)TextButton(onClick={section=11}){Text("تسجيل الدخول")}
                Button(enabled=googleAccount!=null&&!cloudBusy&&(!backupEncrypt||backupPassword.length>=8),onClick={startCloud(false)},modifier=Modifier.fillMaxWidth()){Text(if(backupEncrypt) "رفع نسخة مشفرة" else "رفع نسخة احتياطية")}
                OutlinedButton(enabled=googleAccount!=null&&!cloudBusy,onClick={startCloud(true)},modifier=Modifier.fillMaxWidth()){Text("استعادة أحدث نسخة")}
                if(cloudBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        if(section == 1 && recordsTab==1){
            val reads=remember(savedIds,syncRevision,deletionRevision,remittanceRevision){savedIds.map{runCatching{store.read(it)}}}
            if(reads.any{it.isFailure})Text("تعذر قراءة بعض الكشوف؛ الإجماليات لا تشملها",color=MaterialTheme.colorScheme.error)
            CashRemittanceSection(reads.mapNotNull{it.getOrNull()},::openSavedSheet,::openRemittance,{remitHistory=it.id})
        }
        if(section == 1 && recordsTab==0) {
            var sheetQuery by remember { mutableStateOf("") }
            CashCompactRecordsSearch(sheetQuery,{sheetQuery=it})
            val reads=remember(savedIds,syncRevision,deletionRevision,remittanceRevision){savedIds.map{runCatching{store.read(it)}}}
            if(reads.any{it.isFailure})Text("تعذر قراءة بعض الكشوف",color=MaterialTheme.colorScheme.error)
            val visible=reads.mapNotNull{it.getOrNull()}.filter{saved->sheetQuery.isBlank()||CatalogSearch.normalize(saved.number+" "+saved.date+" "+saved.agentName).contains(CatalogSearch.normalize(sheetQuery.trim()))}.sortedByDescending{it.date}
            Text("الكشوف المحفوظة ("+visible.size+")",style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold,modifier=Modifier.padding(vertical=3.dp))
            if(visible.isEmpty())CashEmptyState(if(savedIds.isEmpty())"لا توجد كشوف محفوظة" else "لا توجد نتائج مطابقة","سجل التحصيل واحفظ الكشف ليظهر هنا.")
            visible.forEach{saved->key(saved.id){
                val printAction:(()->Unit)?=if(saved.invoices.isNotEmpty()&&saved.agentName.isNotBlank()&&saved.agentCode.isNotBlank()) { {requestPrint(saved)} } else null
                CashSavedSheetCard(saved, print=printAction, delete={deleteStep=1;deleteSheet=if(saved.id==sheetId)sheet else saved},remit={openRemittance(saved)},history={remitHistory=saved.id}){openSavedSheet(saved.id)}
            }}
        }
        }
        if(showAddFab){
            FloatingActionButton(
                onClick={
                    val alreadyEditor=section==0
                    openCollectionEntry()
                    if(alreadyEditor&&section==0)contentScope.launch{contentScroll.animateScrollTo(0)}
                },
                modifier=Modifier.align(Alignment.BottomStart).padding(10.dp).size(48.dp),
                shape=CircleShape,containerColor=MaterialTheme.colorScheme.primary,contentColor=MaterialTheme.colorScheme.onPrimary
            ){Icon(painterResource(R.drawable.ht_add),contentDescription="إضافة تحصيل",modifier=Modifier.size(24.dp))}
        }
        }
        }
        if(notice.isNotBlank()&&section!=13){
            Surface(color=MaterialTheme.colorScheme.surfaceVariant){
                Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=2.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(notice,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                    TextButton(onClick={notice=""}){Text("إغلاق")}
                }
            }
        }
        if(section==0&&!cloudBusy){
            Surface(color=MaterialTheme.colorScheme.surface,shadowElevation=2.dp){
                Row(Modifier.fillMaxWidth().padding(8.dp),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically){
                    if(!recordsOnly){
                        Button(onClick={addCollectionToDraft()},modifier=Modifier.fillMaxWidth().heightIn(min=46.dp),shape=RoundedCornerShape(9.dp)){Text("إضافة التحصيل")}
                    }else{
                        Button(onClick={finishInput();recordsOnly=false},modifier=Modifier.weight(1.3f).heightIn(min=44.dp),shape=RoundedCornerShape(9.dp),contentPadding=PaddingValues(4.dp)){Text("إضافة تحصيل",style=MaterialTheme.typography.labelMedium)}
                        OutlinedButton(onClick={saveCurrentSheet()},modifier=Modifier.weight(1f).heightIn(min=44.dp),shape=RoundedCornerShape(9.dp),contentPadding=PaddingValues(4.dp)){Text("حفظ")}
                        OutlinedButton(onClick={requestPrint(sheet)},enabled=printable,modifier=Modifier.weight(1f).heightIn(min=44.dp),shape=RoundedCornerShape(9.dp),contentPadding=PaddingValues(4.dp)){Text("طباعة")}
                    }
                }
            }
        }else if(section in listOf(13,1,3,7,5)&&historyCustomer==null&&!keyboardVisible){
            CashCompactBottomTabs(section,!cloudBusy){id->
                if(section!=id){notice="";historyCustomer=null;section=id}
            }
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
    onNext: () -> Unit,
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
    val next:()->Unit={open=false;all=false;onNext()}
    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = query,
            onValueChange = { value -> change(value); all = false; open = true },
            label = { Text("العميل *") },
            placeholder = { Text("اكتب الاسم أو الكود أو اختر") },
            singleLine = true,
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next),keyboardActions=cashKeyboardActions(next),
            modifier = Modifier.fillMaxWidth().cashEnter(next).testTag("collect-customer").onSizeChanged { fieldWidth = it.width }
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
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Image(painterResource(R.drawable.ct_mark),"CashTracker",Modifier.size(64.dp),contentScale=ContentScale.Fit)
                Column(Modifier.weight(1f)){
                    Text("CashTracker",style=MaterialTheme.typography.titleLarge,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold)
                    Text("الإصدار "+version.ifBlank{"—"},style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text("إدارة تحصيل العملاء والتوريد للشركة، ومتابعة الأرصدة وطباعة الكشوف.",style=MaterialTheme.typography.bodySmall)
        }
    }
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
        Column(Modifier.padding(horizontal=12.dp,vertical=6.dp)){
            TextButton(onClick={privacy=true},modifier=Modifier.fillMaxWidth(),contentPadding=PaddingValues(vertical=4.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Icon(painterResource(R.drawable.ht_info),null,Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp));Text("سياسة الخصوصية",Modifier.weight(1f));Text("‹")
                }
            }
            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
            DetailLine("الدعم الفني","AppCore.web@gmail.com")
        }
    }
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
        Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Image(painterResource(if(dark) R.drawable.ka_dark else R.drawable.ka_light),"K.A",Modifier.size(76.dp),contentScale=ContentScale.Fit)
            Column(Modifier.weight(1f)){
                Text("التطوير",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Developed by K.A",style=MaterialTheme.typography.titleMedium)
            }
        }
    }
    if(privacy) AlertDialog(
        onDismissRequest={privacy=false},
        title={Text("سياسة الخصوصية")},
        text={Column(Modifier.heightIn(max=440.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text("بيانات العمل",style=MaterialTheme.typography.titleSmall)
            Text("يحفظ التطبيق بيانات المندوب والعملاء والفواتير والمدفوعات والمرفقات في مساحة التطبيق على الجهاز. يمكنك العمل دون ربط Google Drive.")
            Text("حساب التطبيق",style=MaterialTheme.typography.titleSmall)
            Text("عند تسجيل الدخول بحساب Google، يُسجّل اسمك وبريدك الموثق في AppCore للتعريف بالحساب والدعم. لا تُرسل بيانات العمل إلى هذا السجل. يمكن طلب حذف السجل عبر بريد الدعم، وتسجيل الخروج لا يحذف بيانات العمل أو السجل المركزي.")
            Text("النسخ الاحتياطي والاستعادة",style=MaterialTheme.typography.titleSmall)
            Text("يمكنك حفظ نسخة احتياطية محليًا أو رفعها إلى Google Drive بموافقتك. التشفير بكلمة مرور اختياري. احتفظ بالنسخ غير المشفرة في مكان خاص، وبكلمة مرور النسخة المشفرة لاستعادتها.")
            Text("ملفات PDF والمشاركة",style=MaterialTheme.typography.titleSmall)
            Text("راجع بيانات الكشف والإيصالات قبل تصديرها أو طباعتها أو مشاركتها. يمكن حفظ PDF محليًا أو رفعه بموافقتك إلى مجلد CashTracker PDF في حساب Google المختار. هذه الملفات منفصلة عن النسخ الاحتياطية وليست مشفرة بكلمة مرور. يمكن تفعيل مزامنة PDF اختيارياً من التخزين والمزامنة، بعد الموافقة على نسخ الكشوف المحفوظة إلى حسابك؛ الإيصالات اختيارية.")
            Text("الدعم",style=MaterialTheme.typography.titleSmall)
            Text("للاستفسار عن التطبيق أو الخصوصية: AppCore.web@gmail.com")
        }},
        confirmButton={TextButton(onClick={privacy=false}){Text("إغلاق")}}
    )
}

// Compact working screens share one header instead of a brand header plus a second large title.
@Composable
private fun CashWorkspaceHeader(title:String,onBack:()->Unit,enabled:Boolean){
    val c=MaterialTheme.colorScheme
    Surface(color=c.surface){
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=10.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
            Box(Modifier.size(36.dp).background(c.primaryContainer,RoundedCornerShape(8.dp)).clickable(enabled=enabled,role=Role.Button,onClick=onBack),contentAlignment=Alignment.Center){
                Icon(painterResource(R.drawable.ct_back),contentDescription="رجوع",modifier=Modifier.size(22.dp),tint=c.onPrimaryContainer)
            }
            Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium.copy(fontSize=17.sp),fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)){
                    Image(painterResource(R.drawable.ct_mark),"CashTracker",Modifier.size(27.dp))
                    val wordmark=androidx.compose.ui.text.buildAnnotatedString{
                        append("Cash");pushStyle(androidx.compose.ui.text.SpanStyle(color=c.primary));append("Tracker");pop()
                    }
                    Text(wordmark,style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold,color=c.onSurface,maxLines=1)

                }
            }
        }
    }
    HorizontalDivider(color=c.outlineVariant)
}
@Composable
private fun CashCompactRecordsSearch(value:String,onChange:(String)->Unit,placeholder:String="بحث برقم الكشف أو التاريخ أو المندوب"){
    val c=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(8.dp)
    Row(Modifier.fillMaxWidth().heightIn(min=40.dp).background(c.surface,shape).border(1.dp,c.outlineVariant,shape).padding(horizontal=9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
        Icon(painterResource(R.drawable.ht_search),null,Modifier.size(20.dp),tint=c.onSurfaceVariant)
        BasicTextField(value,onChange,singleLine=true,modifier=Modifier.weight(1f),textStyle=MaterialTheme.typography.bodyMedium.copy(color=c.onSurface),
            decorationBox={inner->Box{if(value.isBlank())Text(placeholder,style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant);inner()}})
        if(value.isNotEmpty())Text("×",Modifier.clickable(role=Role.Button){onChange("")}.padding(6.dp),color=c.onSurfaceVariant)
    }
}
@Composable
private fun CashCompactBottomTabs(section:Int,enabled:Boolean,onSelect:(Int)->Unit){
    val c=MaterialTheme.colorScheme
    Surface(color=c.surface,shadowElevation=2.dp){
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically){
            listOf(Triple(13,R.drawable.ht_box,"المبيعات"),Triple(1,R.drawable.nav_records,"الكشوف"),Triple(3,R.drawable.nav_home,"الرئيسية"),Triple(7,R.drawable.nav_reports,"التقارير"),Triple(5,R.drawable.nav_settings,"الإعدادات")).forEach{(id,asset,label)->
                val active=section==id
                Column(Modifier.weight(1f).heightIn(min=56.dp).semantics{selected=active}.clickable(enabled=enabled,role=Role.Tab){onSelect(id)}.padding(vertical=3.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                    Box(Modifier.width(48.dp).height(27.dp).background(if(active)c.primaryContainer else Color.Transparent,RoundedCornerShape(15.dp)),contentAlignment=Alignment.Center){
                        Icon(painterResource(asset),null,Modifier.size(21.dp),tint=if(active)c.primary else c.onSurfaceVariant)
                    }
                    Text(label,maxLines=1,style=MaterialTheme.typography.labelSmall.copy(fontSize=10.sp),color=if(active)c.primary else c.onSurfaceVariant,fontWeight=if(active)FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}
