package com.cashtracker.app

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay

@Composable internal fun CashAccountPanel(activity:ComponentActivity, onChanged:()->Unit,onStorage:()->Unit){
    var account by remember{mutableStateOf(GoogleAccountSession.current(activity))}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    var registryConsent by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    fun login(){
        val consent=registryConsent
        busy=true;message=""
        scope.launch{
            try{
                val signed=GoogleAccountSession.signIn(activity)
                account=signed;onChanged()
                message=if(consent && AppCoreInstallation.configured()){
                    val saved=try{CashAccountReporter.register(activity,signed.email,true)}
                        catch(e:kotlinx.coroutines.CancellationException){throw e}
                        catch(_:Exception){false}
                    if(saved)"تم تسجيل الدخول والحساب في AppCore"
                    else "تم تسجيل الدخول؛ لم يتأكد تسجيل الحساب في AppCore. يمكنك إعادة المحاولة."
                }else "تم تسجيل الدخول دون إرسال بيانات الحساب إلى AppCore"
            }
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:androidx.credentials.exceptions.GetCredentialCancellationException){message="تم إلغاء تسجيل الدخول"}
            catch(_:Exception){message="تعذر تسجيل الدخول؛ تحقق من تسجيل التطبيق وبصمة التوقيع"}
            finally{busy=false;registryConsent=false}
        }
    }
    FormGroup("حساب Google"){
        val a=account
        if(AppCoreInstallation.configured()){
            Row(verticalAlignment=Alignment.CenterVertically){
                Checkbox(checked=registryConsent,onCheckedChange={registryConsent=it},enabled=!busy)
                Text("أوافق على تسجيل اسمي وبريدي الموثق في AppCore للتعريف بحسابي والدعم.",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
            }
            Text("اختياري؛ لا تُرسل بيانات العملاء أو الفواتير أو الصور إلى AppCore. السجل خاص بالإدارة ويمكن طلب حذفه عبر AppCore.web@gmail.com.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if(a==null){
            Text("يمكنك استخدام التطبيق بدون حساب؛ تحتاج الحساب للمزامنة والنسخ السحابي فقط.")
            Button(enabled=!busy,onClick=::login,modifier=Modifier.fillMaxWidth()){Text("تسجيل الدخول باستخدام Google")}
        }else{
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                CashGoogleAvatar(a)
                Column(Modifier.weight(1f)){Text(a.name.ifBlank{a.email},style=MaterialTheme.typography.titleMedium);Text(a.email,style=MaterialTheme.typography.bodySmall)}
            }
            if(AppCoreInstallation.configured()) OutlinedButton(enabled=!busy&&registryConsent,onClick=::login,modifier=Modifier.fillMaxWidth()){Text("تأكيد حساب Google وتسجيله في AppCore")}
            OutlinedButton(enabled=!busy,onClick=onStorage,modifier=Modifier.fillMaxWidth()){Text("إدارة التخزين والمزامنة")}
            OutlinedButton(enabled=!busy,onClick={busy=true;scope.launch{try{withContext(Dispatchers.IO){GoogleAccountSession.signOut(activity)};account=null;onChanged();message="تم تسجيل الخروج؛ البيانات المحلية محفوظة"}catch(_:Exception){account=GoogleAccountSession.current(activity);onChanged();message="تعذر إكمال تسجيل الخروج"}finally{busy=false}}},modifier=Modifier.fillMaxWidth()){Text("تسجيل الخروج / تبديل الحساب")}
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(message.isNotBlank())Text(message,style=MaterialTheme.typography.bodySmall)
    }
}
@Composable internal fun CashStoragePanel(activity:ComponentActivity,onAccount:()->Unit){
    val scope=rememberCoroutineScope()
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    var status by remember{mutableStateOf(CashSyncPrefs.state(activity))}
    var timestamp by remember{mutableLongStateOf(CashSyncPrefs.time(activity))}
    var linked by remember{mutableStateOf(CashSyncPrefs.linked(activity))}
    var auto by remember{mutableStateOf(CashSyncPrefs.automatic(activity))}
    var localAuto by remember{mutableStateOf(CashSyncPrefs.localAuto(activity))}
    var pdfEnabled by remember{mutableStateOf(CashSyncPrefs.pdfEnabled(activity))}
    var pdfReceipts by remember{mutableStateOf(CashSyncPrefs.pdfReceipts(activity))}
    var pdfStatus by remember{mutableStateOf(CashSyncPrefs.pdfState(activity))}
    var pdfCount by remember{mutableIntStateOf(CashSyncPrefs.pdfCount(activity))}
    var confirmPdf by remember{mutableStateOf(false)}
    var confirmPdfReceipts by remember{mutableStateOf(false)}
    var passwordSet by remember{mutableStateOf(CashSyncPrefs.passwordSet(activity))}
    var passwordDialog by remember{mutableStateOf(false)}
    var password by remember{mutableStateOf("")}
    var confirm by remember{mutableStateOf(false)}
    val a=GoogleAccountSession.current(activity)
    fun refresh(){linked=CashSyncPrefs.linked(activity);auto=CashSyncPrefs.automatic(activity);status=CashSyncPrefs.state(activity);timestamp=CashSyncPrefs.time(activity);passwordSet=CashSyncPrefs.passwordSet(activity);pdfEnabled=CashSyncPrefs.pdfEnabled(activity);pdfReceipts=CashSyncPrefs.pdfReceipts(activity);pdfStatus=CashSyncPrefs.pdfState(activity);pdfCount=CashSyncPrefs.pdfCount(activity)}
    fun authorized(token:String){
        val account=GoogleAccountSession.current(activity)?:run{busy=false;return}
        scope.launch{
            try{withContext(Dispatchers.IO){CashSyncPrefs.link(activity,account);try{DriveSyncStore(activity,account,token).verifyAccount();CashSyncPrefs.auto(activity,true)}catch(e:Exception){CashSyncPrefs.unlink(activity);throw e}};message="تم ربط Google Drive؛ سيتم فحص البيانات قبل المزامنة"}
            catch(_:Exception){message="تعذر ربط Drive بالحساب المحدد"}
            finally{busy=false;refresh()}
        }
    }
    val consent=rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()){result->
        if(result.resultCode==Activity.RESULT_OK)runCatching{DriveAuthorization.grantedToken(Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(result.data))}.onSuccess{authorized(it)}.onFailure{busy=false;message="تعذر تفويض Drive"}
        else {busy=false;message="تم إلغاء التفويض"}
    }
    fun connect(){
        val account=a?:return;busy=true;message=""
        scope.launch{
            try{
                val result=withContext(Dispatchers.IO){DriveAuthorization.request(activity,account)}
                if(result.hasResolution())consent.launch(IntentSenderRequest.Builder(requireNotNull(result.pendingIntent).intentSender).build())
                else authorized(DriveAuthorization.grantedToken(result))
            }catch(_:Exception){busy=false;message="تعذر الاتصال بـ Google Drive"}
        }
    }
    fun sync(){
        busy=true;message=""
        scope.launch{
            try{withContext(Dispatchers.IO){CashSyncCoordinator.sync(activity)};message="تم التحقق من المزامنة"}
            catch(_:Exception){message="لم تكتمل المزامنة؛ راجع الحالة أدناه"}
            finally{busy=false;refresh()}
        }
    }
    LaunchedEffect(Unit){while(true){refresh();delay(1500)}}
    FormGroup("التخزين السحابي"){
        if(a==null){Text("سجّل الدخول أولًا لربط Google Drive");Button(onClick=onAccount,modifier=Modifier.fillMaxWidth()){Text("فتح الحساب")}}
        else {
            DetailLine("الحساب",a.email)
            DetailLine("Google Drive",if(linked)"مرتبط" else "غير مرتبط")
            if(!linked)Button(enabled=!busy,onClick={confirm=true},modifier=Modifier.fillMaxWidth()){Text("ربط Google Drive")}
            else{
                Row(verticalAlignment=Alignment.CenterVertically){Text("المزامنة التلقائية",Modifier.weight(1f));Switch(auto,{CashSyncPrefs.auto(activity,it);refresh()},enabled=!busy)}
                DetailLine("آخر مزامنة",if(timestamp==0L)"لم تتم بعد" else java.text.DateFormat.getDateTimeInstance().format(java.util.Date(timestamp)))
                DetailLine("الحالة",when(status){"syncing"->"جارٍ المزامنة";"synced"->"تم التحقق";"conflict"->"تعارض بيانات – لم يتم استبدال أي سجل";"permission"->"يلزم إعادة التفويض";"password"->"يلزم إدخال كلمة سر النسخة";"account"->"الحساب غير مطابق";"pending"->"في انتظار الاتصال أو حل المشكلة";else->"جاهزة للفحص"})
                Button(enabled=!busy,onClick=::sync,modifier=Modifier.fillMaxWidth()){Text("مزامنة الآن")}
                if(status=="permission")OutlinedButton(enabled=!busy,onClick=::connect,modifier=Modifier.fillMaxWidth()){Text("إعادة التفويض")}
                if(status=="conflict")Text("احتفظنا بالنسخ المحلية والسحابية. لو الكشف المفتوح هو سبب التعارض، افتح كشفًا جديدًا ثم أعد المزامنة. لا تستبدل البيانات يدويًا.",style=MaterialTheme.typography.bodySmall)
                OutlinedButton(enabled=!busy,onClick={CashSyncPrefs.unlink(activity);refresh()},modifier=Modifier.fillMaxWidth()){Text("فصل Google Drive")}
            }
        }
        if(busy||status=="syncing")LinearProgressIndicator(Modifier.fillMaxWidth())
        if(message.isNotBlank())Text(message,style=MaterialTheme.typography.bodySmall)
    }
    if(linked)FormGroup("مزامنة كشوف PDF"){
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("حفظ كشوف PDF على Drive",Modifier.weight(1f))
            Switch(pdfEnabled,{on->
                if(on)confirmPdf=true
                else runCatching{CashSyncPrefs.pdfEnabled(activity,false)}.onFailure{message="تعذر تغيير الإعداد"}
                refresh()
            },enabled=!busy)
        }
        Text("بعد نجاح مزامنة البيانات، تُحفظ نسخة قابلة للطباعة لكل كشف محفوظ، وتُحدّث النسخة نفسها عند التعديل داخل مجلد CashTracker PDF. لا تشمل المسودات ولا تُستخدم لاستعادة البيانات.",
            style=MaterialTheme.typography.bodySmall)
        if(pdfEnabled){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("إضافة إيصالات السداد إلى PDF",Modifier.weight(1f))
                Switch(pdfReceipts,{on->
                    if(on)confirmPdfReceipts=true
                    else runCatching{CashSyncPrefs.pdfReceipts(activity,false)}.onFailure{message="تعذر تغيير الإعداد"}
                    refresh()
                },enabled=!busy)
            }
            Text(if(auto)"تُحدّث الملفات تلقائيًا مع المزامنة. الملفات القديمة لا تُحذف من Drive تلقائيًا."
                 else "المزامنة التلقائية للبيانات متوقفة؛ اختر مزامنة الآن لتحديث ملفات PDF.",
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            DetailLine("حالة PDF",when(pdfStatus){
                "syncing"->"جارٍ تجهيز الكشوف"
                "synced"->"تم التحقق من $pdfCount كشف"
                "pending"->"بانتظار استكمال تحديث الكشوف"
                "waiting_data"->"في انتظار نجاح مزامنة البيانات"
                "permission"->"يلزم إعادة تفويض Drive"
                "conflict"->"بعض ملفات PDF مختلفة؛ لم تُستبدل"
                "render"->"تعذر تجهيز بعض الكشوف؛ راجع بياناتها"
                else->"جاهزة في المزامنة القادمة"
            })
            if(pdfStatus=="syncing")LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    if(confirmPdf)AlertDialog(onDismissRequest={confirmPdf=false},title={Text("مزامنة كشوف PDF؟")},
        text={Text("ستُرفع الكشوف المحفوظة الحالية والجديدة إلى مجلد CashTracker PDF في حساب "+a?.email+". ملفات PDF قابلة للقراءة وليست مشفرة بكلمة مرور حتى لو كانت مزامنة البيانات مشفرة. الإيصالات غير مضافة افتراضيًا.")},
        confirmButton={TextButton(onClick={confirmPdf=false;runCatching{CashSyncPrefs.pdfEnabled(activity,true)}.onFailure{message="تعذر تفعيل مزامنة PDF"};refresh()}){Text("تفعيل")}},
        dismissButton={TextButton(onClick={confirmPdf=false}){Text("إلغاء")}})
    if(confirmPdfReceipts)AlertDialog(onDismissRequest={confirmPdfReceipts=false},title={Text("إرفاق إيصالات السداد؟")},
        text={Text("سيتم تضمين الإيصالات المحفوظة في نسخ PDF القادمة على Google Drive. قد يزيد ذلك حجم الملفات واستهلاك الإنترنت.")},
        confirmButton={TextButton(onClick={confirmPdfReceipts=false;runCatching{CashSyncPrefs.pdfReceipts(activity,true)}.onFailure{message="تعذر تغيير الإعداد"};refresh()}){Text("تفعيل الإيصالات")}},
        dismissButton={TextButton(onClick={confirmPdfReceipts=false}){Text("إلغاء")}})
    if(linked)FormGroup("تشفير المزامنة (اختياري)"){
        DetailLine("كلمة السر",if(passwordSet)"محفوظة بأمان على الجهاز" else "غير مفعّلة")
        Text("بدون كلمة سر تُحمى الملفات بواسطة حساب Google وصلاحيات Drive؛ لا يوجد تشفير إضافي بكلمة سر. النسخ المشفرة تحتاج نفس كلمة السر على الأجهزة الأخرى.",style=MaterialTheme.typography.bodySmall)
        OutlinedButton(enabled=!busy,onClick={password="";passwordDialog=true},modifier=Modifier.fillMaxWidth()){Text(if(passwordSet)"تعديل كلمة السر" else "إعداد كلمة سر اختيارية")}
        if(passwordSet)TextButton(enabled=!busy,onClick={CashSyncPrefs.setPassword(activity,"");refresh();message="أزيلت كلمة السر المحلية فقط؛ النسخ المشفرة السابقة لم تتغير"}){Text("إزالة كلمة السر من الجهاز")}
    }
    FormGroup("النسخ المحلي التلقائي"){
        Row(verticalAlignment=Alignment.CenterVertically){Text("نسخة يومية خاصة بالتطبيق",Modifier.weight(1f));Switch(localAuto,{localAuto=it;CashSyncPrefs.localAuto(activity,it)})}
        Text("تُحفظ آخر 7 نسخ داخل مساحة التطبيق الخاصة. استخدم تصدير النسخة الاحتياطية للحماية عند حذف التطبيق.",style=MaterialTheme.typography.bodySmall)
    }
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("ربط حساب Google Drive؟")},text={Text("قد تُرفع بيانات التحصيل والعملاء والمرفقات المحفوظة إلى حساب "+a?.email+". كلمة سر المزامنة اختيارية. لن تُستبدل البيانات المتعارضة تلقائيًا.")},confirmButton={TextButton(onClick={confirm=false;connect()}){Text("ربط")}},dismissButton={TextButton(onClick={confirm=false}){Text("إلغاء")}})
    if(passwordDialog)AlertDialog(onDismissRequest={passwordDialog=false},title={Text("كلمة سر المزامنة")},text={OutlinedTextField(password,{password=it},label={Text("8 أحرف على الأقل")},visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())},confirmButton={TextButton(enabled=password.length>=8,onClick={runCatching{CashSyncPrefs.setPassword(activity,password)}.onSuccess{passwordDialog=false;password="";refresh()}.onFailure{message="تعذر حفظ كلمة السر"}}){Text("حفظ")}},dismissButton={TextButton(onClick={passwordDialog=false;password=""}){Text("إلغاء")}})
}

@Composable private fun CashGoogleAvatar(a:GoogleAccountSession.Account){
    val bitmap by produceState<android.graphics.Bitmap?>(null,a.photo){
        value=withContext(Dispatchers.IO){runCatching{
            val url=java.net.URL(a.photo?:return@runCatching null)
            require(url.protocol=="https"&&(url.host=="googleusercontent.com"||url.host.endsWith(".googleusercontent.com")))
            val c=url.openConnection() as java.net.HttpURLConnection
            c.connectTimeout=5000;c.readTimeout=5000;c.instanceFollowRedirects=false
            try{require(c.responseCode==200);val data=c.inputStream.use{i->val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(4096);while(true){val n=i.read(buffer);if(n<0)break;require(out.size()+n<=1024*1024);out.write(buffer,0,n)};out.toByteArray()};android.graphics.BitmapFactory.decodeByteArray(data,0,data.size)}finally{c.disconnect()}
        }.getOrNull()}
    }
    Surface(shape=androidx.compose.foundation.shape.CircleShape,color=MaterialTheme.colorScheme.primaryContainer,modifier=Modifier.size(48.dp)){
        val b=bitmap
        if(b!=null)androidx.compose.foundation.Image(b.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=androidx.compose.ui.layout.ContentScale.Crop)
        else Box(contentAlignment=Alignment.Center){Text(a.name.ifBlank{a.email}.take(1).uppercase(),style=MaterialTheme.typography.titleLarge)}
    }
}
