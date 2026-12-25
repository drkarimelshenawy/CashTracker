package com.cashtracker.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** The setup marker is independent from all business, account, sync and permission state. */
internal object CashOnboardingPrefs {
    private fun prefs(c:Context)=c.getSharedPreferences("ct_welcome_v1",Context.MODE_PRIVATE)
    private fun profile(c:Context)=c.getSharedPreferences("cashtracker_agent_profile",Context.MODE_PRIVATE)

    fun enterIfNeeded(c:Context):Boolean{
        val p=prefs(c)
        val rep=profile(c)
        val existingRepresentative=rep.getString("name",null).orEmpty().isNotBlank()||
            rep.getString("code",null).orEmpty().isNotBlank()
        val businessFiles=listOf("active-draft.json","active-draft.json.bak","active-draft.json.new",
            "customers.json","customers.json.bak","customers.json.new","collections","receipts","invoice-photos",
            "ct-sync-recovery","ct-sync-rollback","ct-auto-backups")
        val filesPresent=businessFiles.any { name ->
            val f=File(c.filesDir,name)
            f.exists()&&(f.isFile||f.list()?.isNotEmpty()!=false)
        }
        @Suppress("DEPRECATION")
        val upgraded=runCatching{
            c.packageManager.getPackageInfo(c.packageName,0).let{it.lastUpdateTime>it.firstInstallTime}
        }.getOrDefault(true)
        // The installation may also predate this wizard without exposing an install-time change.
        val existingIdentity=c.getSharedPreferences("ct_google_identity",Context.MODE_PRIVATE)
            .getString("email",null).orEmpty().isNotBlank()
        val existingAppState=c.getSharedPreferences("ct_appcore_installation",Context.MODE_PRIVATE)
            .contains("notifications")||existingIdentity
        val show=CashOnboardingPolicy.shouldShow(p.getBoolean("completed",false),p.getBoolean("started",false),
            existingRepresentative,filesPresent,upgraded||existingAppState)
        if(show&&!p.getBoolean("started",false))p.edit().putBoolean("started",true).commit()
        return show
    }

    fun step(c:Context)=prefs(c).getInt("step",CashOnboardingPolicy.NOTIFICATIONS)
    fun step(c:Context,step:Int){prefs(c).edit().putInt("step",step).apply()}
    fun permissionRequested(c:Context)=prefs(c).getBoolean("permissionRequested",false)
    fun markPermissionRequested(c:Context){prefs(c).edit().putBoolean("permissionRequested",true).commit()}
    fun finish(c:Context,name:String,code:String):Boolean {
        if(!CashOnboardingPolicy.canFinish(name,code,AppCoreInstallation.enabled(c)))return false
        // Same representative preferences used by normal Settings. Do not edit drafts or saved sheets.
        if(!profile(c).edit().putString("name",name.trim()).putString("code",code.trim()).commit())return false
        return prefs(c).edit().putBoolean("completed",true).commit()
    }
}

@Composable internal fun CashWelcome(activity:ComponentActivity,foreground:Boolean,reportScope:CoroutineScope,onComplete:()->Unit){
    val scope=rememberCoroutineScope()
    var step by rememberSaveable{mutableIntStateOf(CashOnboardingPolicy.resumeStep(
        CashOnboardingPrefs.step(activity),AppCoreInstallation.enabled(activity)))}
    var message by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var reportMessage by remember{mutableStateOf("")}
    var account by remember{mutableStateOf(GoogleAccountSession.current(activity))}
    var linked by remember{mutableStateOf(CashSyncPrefs.linked(activity))}
    var registryConsent by remember{mutableStateOf(false)}
    var confirmDrive by remember{mutableStateOf(false)}
    var requestedDriveUid by rememberSaveable{mutableStateOf<String?>(null)}
    var settingsPending by rememberSaveable{mutableStateOf(false)}
    var representative by rememberSaveable{mutableStateOf("")}
    var repCode by rememberSaveable{mutableStateOf("")}

    fun go(next:Int){
        step=next
        CashOnboardingPrefs.step(activity,next)
        message=""
    }
    fun activateNotifications(){
        if(!AppCoreInstallation.androidPermissionGranted(activity)){
            message="اسمح بإشعارات CashTracker من إعدادات الهاتف للمتابعة."
            return
        }
        runCatching{AppCoreInstallation.setConsent(activity,true)}.onSuccess{
            if(AppCoreInstallation.enabled(activity))go(CashOnboardingPolicy.ACCOUNT)
            else message="تعذر تفعيل الإشعارات. راجع إعدادات الهاتف."
        }.onFailure{message="تعذر حفظ إعداد الإشعارات. حاول مرة أخرى."}
    }
    val requestPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted&&AppCoreInstallation.androidPermissionGranted(activity))activateNotifications()
        else message="الإشعارات مطلوبة لإكمال الإعداد الأول. يمكنك السماح بها من إعدادات الهاتف."
    }
    val openSettings=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){
        settingsPending=false
        if(step==CashOnboardingPolicy.NOTIFICATIONS&&AppCoreInstallation.androidPermissionGranted(activity))activateNotifications()
        else message="فعّل إشعارات التطبيق من إعدادات الهاتف ثم ارجع."
    }
    fun showNotificationSettings(){
        settingsPending=true
        val intent=Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,activity.packageName)
        runCatching{openSettings.launch(intent)}.onFailure{
            runCatching{openSettings.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:"+activity.packageName)))}.onFailure{
                settingsPending=false;message="افتح إعدادات الهاتف ثم التطبيقات ثم CashTracker وفعّل الإشعارات."
            }
        }
    }
    fun requestNotifications(){
        message=""
        if(AppCoreInstallation.androidPermissionGranted(activity)){activateNotifications();return}
        val runtimeMissing=Build.VERSION.SDK_INT>=33&&ContextCompat.checkSelfPermission(activity,
            Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED
        if(runtimeMissing&&(!CashOnboardingPrefs.permissionRequested(activity)||
                ActivityCompat.shouldShowRequestPermissionRationale(activity,Manifest.permission.POST_NOTIFICATIONS))){
            CashOnboardingPrefs.markPermissionRequested(activity)
            requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }else showNotificationSettings()
    }
    LaunchedEffect(foreground){
        if(foreground){
            account=GoogleAccountSession.current(activity);linked=CashSyncPrefs.linked(activity)
            if(AppCoreInstallation.consent(activity)&&!AppCoreInstallation.androidPermissionGranted(activity))AppCoreInstallation.refresh(activity,true)
            if(step!=CashOnboardingPolicy.NOTIFICATIONS&&!AppCoreInstallation.enabled(activity)){
                go(CashOnboardingPolicy.NOTIFICATIONS)
                message="فعّل الإشعارات أولًا للمتابعة."
            }
            // Recheck on actual return from Settings; never infer a grant from the button press.
            if(settingsPending&&step==CashOnboardingPolicy.NOTIFICATIONS&&AppCoreInstallation.androidPermissionGranted(activity)){
                settingsPending=false
                activateNotifications()
            }
        }
    }

    fun signIn(){
        val consent=registryConsent
        busy=true;message="";reportMessage=""
        scope.launch{
            try{
                val signed=GoogleAccountSession.signIn(activity)
                account=signed;linked=CashSyncPrefs.linked(activity)
                message="تم تسجيل الدخول إلى حسابك."
                // Use the same verified account reporter as Settings. The registry is a separate opt-in.
                if(consent&&AppCoreInstallation.configured()){
                    reportMessage="جارٍ تأكيد تسجيل الحساب في AppCore…"
                    reportScope.launch {
                        val saved=try{CashAccountReporter.register(activity,signed.email,true)}
                            catch(e:CancellationException){throw e}
                            catch(_:Exception){false}
                        reportMessage=if(saved)"تم تأكيد تسجيل الحساب في AppCore."
                        else "لم يتأكد تسجيل الحساب في AppCore؛ يمكنك إعادة المحاولة من إعدادات الحساب."
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(_:androidx.credentials.exceptions.GetCredentialCancellationException){message="تم إلغاء تسجيل الدخول. يمكنك التخطي والمحاولة لاحقًا."}
            catch(_:Exception){message="تعذر تسجيل الدخول الآن. يمكنك التخطي والعمل دون إنترنت."}
            finally{busy=false;registryConsent=false}
        }
    }

    val driveSession=remember(activity){GoogleDriveSession(activity)}
    fun finishDriveLink(token:String){
        val selected=GoogleAccountSession.current(activity)
        val expected=requestedDriveUid
        if(selected==null||selected.uid!=expected){busy=false;requestedDriveUid=null;message="الحساب غير مطابق. حاول مرة أخرى.";return}
        busy=true
        scope.launch{
            try{
                withContext(Dispatchers.IO){
                    // Same verified link and sync participants used by CashStoragePanel.
                    CashSyncPrefs.link(activity,selected)
                    try{
                        DriveSyncStore(activity,selected,token).verifyAccount()
                        CashSyncPrefs.auto(activity,true)
                    }catch(e:Exception){
                        if(CashSyncPrefs.uid(activity)==selected.uid)CashSyncPrefs.unlink(activity)
                        throw e
                    }
                }
                linked=CashSyncPrefs.linked(activity)
                message="تم ربط Google Drive. ستتم المزامنة الآمنة عند توفر الاتصال."
            }catch(e:CancellationException){throw e}
            catch(_:Exception){message="تعذر ربط Google Drive. يمكنك المتابعة دون مزامنة."}
            finally{busy=false;requestedDriveUid=null;linked=CashSyncPrefs.linked(activity)}
        }
    }
    val driveConsent=rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()){result->
        if(result.resultCode==Activity.RESULT_OK){
            runCatching{driveSession.complete(result.data)}.onSuccess{finishDriveLink(it)}.onFailure{
                busy=false;requestedDriveUid=null;message="تعذر تأكيد تفويض Drive."
            }
        }else{busy=false;requestedDriveUid=null;message="تم إلغاء التفويض. بياناتك على الجهاز محفوظة."}
    }
    fun requestDrive(){
        val selected=GoogleAccountSession.current(activity)?:return
        if(CashSyncPrefs.linked(activity)){linked=true;return}
        busy=true;requestedDriveUid=selected.uid;message=""
        driveSession.authorize(onToken=::finishDriveLink,onResolution={pending->
            runCatching{driveConsent.launch(IntentSenderRequest.Builder(pending.intentSender).build())}
                .onFailure{busy=false;requestedDriveUid=null;message="تعذر فتح تفويض Drive."}
        },onError={busy=false;requestedDriveUid=null;message="تعذر ربط Drive؛ يمكنك المتابعة دون مزامنة."})
    }

    BackHandler {
        if(!busy){
            if(step>CashOnboardingPolicy.NOTIFICATIONS)go(step-1)
            else activity.finish()
        }
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal=20.dp),contentAlignment=Alignment.TopCenter){
        Column(Modifier.widthIn(max=480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=20.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Image(painterResource(R.drawable.ct_mark),null,Modifier.size(48.dp))
                Column(Modifier.weight(1f)){
                    Text("CashTracker",style=MaterialTheme.typography.titleLarge)
                    Text("إعداد لمرة واحدة · ${step+1} من 3",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if(step>0)TextButton(enabled=!busy,onClick={go(step-1)}){Text("رجوع")}
            }
            LinearProgressIndicator(progress={(step+1)/3f},modifier=Modifier.fillMaxWidth())
            Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),
                colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
                Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                    when(step){
                        CashOnboardingPolicy.NOTIFICATIONS->{
                            CashIconTile(R.drawable.ct_notification)
                            Text("أهلًا بك في CashTracker",style=MaterialTheme.typography.headlineMedium)
                            Text("تابع التحصيل والتوريد في مكان واحد.",style=MaterialTheme.typography.bodyLarge)
                            Text("فعّل الإشعارات المهمة للتحديثات والتنبيهات. يتطلب الإعداد الأول السماح بها من Android؛ لن نفعّلها دون موافقتك.")
                            Button(onClick=::requestNotifications,modifier=Modifier.fillMaxWidth()){Text("تفعيل الإشعارات والمتابعة")}
                            if(CashOnboardingPrefs.permissionRequested(activity)&&!AppCoreInstallation.androidPermissionGranted(activity))
                                TextButton(onClick=::showNotificationSettings,modifier=Modifier.fillMaxWidth()){Text("فتح إعدادات الهاتف")}
                        }
                        CashOnboardingPolicy.ACCOUNT->{
                            CashIconTile(R.drawable.ht_person)
                            Text("حافظ على حسابك",style=MaterialTheme.typography.headlineMedium)
                            val signed=account
                            if(signed==null){
                                Text("ننصح بربط حساب Google الشخصي، لتسهيل استعادة بياناتك بعد ربط Drive. ويمكنك استخدام التطبيق دون حساب.")
                                if(AppCoreInstallation.configured()){
                                    Row(verticalAlignment=Alignment.CenterVertically){
                                        Checkbox(checked=registryConsent,onCheckedChange={registryConsent=it},enabled=!busy)
                                        Text("أوافق على تسجيل اسمي وبريدي الموثق في AppCore للتعريف بالحساب والدعم.",
                                            modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                                    }
                                    Text("اختياري، لا يشمل بيانات التحصيل أو الصور. يمكنك طلب حذف السجل عبر AppCore.web@gmail.com.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Button(enabled=!busy,onClick=::signIn,modifier=Modifier.fillMaxWidth()){Text("تسجيل الدخول باستخدام Google")}
                                TextButton(enabled=!busy,onClick={go(CashOnboardingPolicy.REPRESENTATIVE)},modifier=Modifier.fillMaxWidth()){Text("تخطي الآن")}
                            }else{
                                DetailLine("الحساب",signed.email)
                                if(linked){
                                    Text("Google Drive مرتبط. المزامنة مستقلة عن حساب التطبيق.")
                                    Button(enabled=!busy,onClick={go(CashOnboardingPolicy.REPRESENTATIVE)},modifier=Modifier.fillMaxWidth()){Text("متابعة")}
                                }else{
                                    Text("يمكنك اختيار مزامنة سجلاتك مع Google Drive. ستظل بياناتك المحلية محفوظة إن تخطيت هذه الخطوة.")
                                    Button(enabled=!busy,onClick={confirmDrive=true},modifier=Modifier.fillMaxWidth()){Text("ربط Google Drive والمزامنة")}
                                    TextButton(enabled=!busy,onClick={go(CashOnboardingPolicy.REPRESENTATIVE)},modifier=Modifier.fillMaxWidth()){Text("متابعة بدون مزامنة")}
                                }
                                if(reportMessage.isNotBlank())Text(reportMessage,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        else->{
                            CashIconTile(R.drawable.ht_people)
                            Text("بيانات المندوب",style=MaterialTheme.typography.headlineMedium)
                            Text("تُستخدم تلقائيًا عند إنشاء كشف توريد جديد. يمكنك تعديلها من إعدادات التطبيق لاحقًا.")
                            OutlinedTextField(representative,{representative=it},label={Text("اسم المندوب")},
                                modifier=Modifier.fillMaxWidth(),singleLine=true,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next))
                            OutlinedTextField(repCode,{repCode=it},label={Text("كود المندوب")},
                                modifier=Modifier.fillMaxWidth(),singleLine=true,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done))
                            Button(enabled=representative.isNotBlank()&&repCode.isNotBlank(),modifier=Modifier.fillMaxWidth(),onClick={
                                if(!AppCoreInstallation.enabled(activity)){
                                    go(CashOnboardingPolicy.NOTIFICATIONS);message="فعّل الإشعارات أولًا للمتابعة."
                                }else if(CashOnboardingPrefs.finish(activity,representative,repCode))onComplete()
                                else message="تعذر حفظ بيانات المندوب. حاول مرة أخرى."
                            }){Text("ابدأ استخدام CashTracker")}
                        }
                    }
                    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                    if(message.isNotBlank())Text(message,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if(confirmDrive)AlertDialog(onDismissRequest={confirmDrive=false},
        title={Text("ربط Google Drive والمزامنة؟")},
        text={Text("قد تُرفع بيانات التحصيل والعملاء والمرفقات المحفوظة إلى حساب "+account?.email+". كلمة سر المزامنة اختيارية، ولن تُستبدل البيانات المتعارضة تلقائيًا.")},
        confirmButton={TextButton(onClick={confirmDrive=false;requestDrive()}){Text("موافق، ربط ومزامنة")}},
        dismissButton={TextButton(onClick={confirmDrive=false}){Text("إلغاء")}})
}
