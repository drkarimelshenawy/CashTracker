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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The setup marker is independent from all business, account, sync and permission state. */
internal object CashOnboardingPrefs {
    private fun prefs(c:Context)=c.getSharedPreferences("ct_welcome_v1",Context.MODE_PRIVATE)
    private fun profile(c:Context)=CashVault.preferences(c,"cashtracker_agent_profile")

    fun enterIfNeeded(c:Context):Boolean{
        CashVault.prepareLegacy(c)
        val p=prefs(c)
        val rep=profile(c)
        val show=CashOnboardingPolicy.shouldShow(p.getBoolean("completed",false),p.getBoolean("started",false),
            rep.getString("name",null).orEmpty(),rep.getString("code",null).orEmpty(),AppCoreInstallation.enabled(c),GoogleAccountSession.verifiedForAccess(c))
        // Preserve the real profile and business records. Reset only an invalid
        // completion marker and start/resume this wizard.
        if(show&&(!p.getBoolean("started",false)||p.getBoolean("completed",false))){
            p.edit().putBoolean("started",true).putBoolean("completed",false)
                .putInt("step",if(p.getBoolean("completed",false)&&AppCoreInstallation.enabled(c))CashOnboardingPolicy.ACCOUNT else CashOnboardingPolicy.NOTIFICATIONS).commit()
        }
        return show
    }

    fun representativeName(c:Context)=profile(c).getString("name",null).orEmpty()
    fun representativeCode(c:Context)=profile(c).getString("code",null).orEmpty()
    fun step(c:Context)=prefs(c).getInt("step",CashOnboardingPolicy.NOTIFICATIONS)
    fun step(c:Context,step:Int){prefs(c).edit().putInt("step",step).apply()}
    fun permissionRequested(c:Context)=prefs(c).getBoolean("permissionRequested",false)
    fun markPermissionRequested(c:Context){prefs(c).edit().putBoolean("permissionRequested",true).commit()}
    fun finish(c:Context,name:String,code:String):Boolean {
        if(!CashOnboardingPolicy.canFinish(name,code,AppCoreInstallation.enabled(c),GoogleAccountSession.verifiedForAccess(c)))return false
        // Same representative preferences used by normal Settings. Do not edit drafts or saved sheets.
        if(!profile(c).edit().putString("name",name.trim()).putString("code",invoiceDigits(code)).commit())return false
        return prefs(c).edit().putBoolean("completed",true).commit()
    }
}

@Composable internal fun CashWelcome(activity:ComponentActivity,foreground:Boolean,onComplete:()->Unit){
    val scope=rememberCoroutineScope()
    val finishInput=cashFinishInput()
    val repCodeFocus=remember{FocusRequester()}
    val nextRepCode:()->Unit={repCodeFocus.requestFocus()}
    var step by rememberSaveable{mutableIntStateOf(CashOnboardingPolicy.resumeStep(
        CashOnboardingPrefs.step(activity),AppCoreInstallation.enabled(activity),GoogleAccountSession.verifiedForAccess(activity)))}
    var message by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var retryRequired by remember{mutableStateOf(GoogleAccountSession.registryRetryRequired(activity))}
    var account by remember{mutableStateOf(GoogleAccountSession.current(activity).takeIf{GoogleAccountSession.verifiedForAccess(activity)})}
    var linked by remember{mutableStateOf(CashSyncPrefs.linked(activity))}
    var confirmDrive by remember{mutableStateOf(false)}
    var requestedDriveUid by rememberSaveable{mutableStateOf<String?>(null)}
    var settingsPending by rememberSaveable{mutableStateOf(false)}
    var representative by rememberSaveable{mutableStateOf(CashOnboardingPrefs.representativeName(activity))}
    var repCode by rememberSaveable{mutableStateOf(CashOnboardingPrefs.representativeCode(activity).let{if(isInvoiceDigits(it))invoiceDigits(it) else ""})}
    // One automatic verification per verified account session in this welcome flow.
    // This is a UI state, not an access token or license grant.
    val accountEpoch=account?.let{GoogleAccountSession.vaultSessionEpoch(activity)}
    val canVerify=accountEpoch!=null&&step!=CashOnboardingPolicy.NOTIFICATIONS
    var licensePhase by remember(accountEpoch){mutableStateOf(CashLoginLicensePhase.IDLE)}
    var trialInfo by remember(accountEpoch){mutableStateOf<com.cashtracker.app.licensing.LeaseGate.DisplayInfo?>(null)}
    var pendingSignature by rememberSaveable(accountEpoch){mutableStateOf<String?>(null)}
    var signatureBusy by remember{mutableStateOf(false)}
    var signaturePickerEpoch by rememberSaveable{mutableStateOf<String?>(null)}
    var existingSignature by remember{mutableStateOf(false)}
    val chooseSignature=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){ uri->
        val expected=signaturePickerEpoch
        signaturePickerEpoch=null
        if(uri!=null&&expected!=null&&expected==GoogleAccountSession.vaultSessionEpoch(activity)
            &&step==CashOnboardingPolicy.REPRESENTATIVE&&licensePhase==CashLoginLicensePhase.ALLOWED){
            // Keep only the chosen document URI until the explicit save; do not copy raw image bytes here.
            pendingSignature=uri.toString()
        }
    }

    LaunchedEffect(accountEpoch,canVerify){
        val epoch=accountEpoch?:return@LaunchedEffect
        if(!CashLoginVerificationPolicy.shouldStart(epoch,canVerify,licensePhase.name))return@LaunchedEffect
        licensePhase=CashLoginLicensePhase.CHECKING
        val accepted=withContext(Dispatchers.IO){
            runCatching{
                if(GoogleAccountSession.vaultSessionEpoch(activity)!=epoch)return@runCatching false
                if(!CashLicenseRuntime.active(activity))CashLicenseRuntime.authorize(activity,"")
                CashLoginVerificationPolicy.verified(epoch,GoogleAccountSession.vaultSessionEpoch(activity),CashLicenseRuntime.active(activity))
            }.getOrDefault(false)
        }
        if(GoogleAccountSession.vaultSessionEpoch(activity)!=epoch)return@LaunchedEffect
        if(accepted){
            trialInfo=withContext(Dispatchers.IO){CashLicenseRuntime.settingsInfo(activity)?.lease?.takeIf{it.automaticTrial}}
            if(GoogleAccountSession.vaultSessionEpoch(activity)!=epoch)return@LaunchedEffect
            licensePhase=CashLoginLicensePhase.VERIFIED
            delay(if(trialInfo!=null)2000L else 850L)
            licensePhase=if(withContext(Dispatchers.IO){CashLoginVerificationPolicy.verified(epoch,GoogleAccountSession.vaultSessionEpoch(activity),CashLicenseRuntime.active(activity))})
                CashLoginLicensePhase.ALLOWED else CashLoginLicensePhase.BLOCKED
            if(licensePhase==CashLoginLicensePhase.ALLOWED)CashSyncPrefs.schedule(activity)
        }else licensePhase=CashLoginLicensePhase.BLOCKED
    }
    LaunchedEffect(accountEpoch,licensePhase,step,representative,repCode){
        existingSignature=if(licensePhase==CashLoginLicensePhase.ALLOWED&&step==CashOnboardingPolicy.REPRESENTATIVE
            &&representative.isNotBlank()&&isInvoiceDigits(repCode))withContext(Dispatchers.IO){
            runCatching{CashVault.openOrNull(activity)?.let{AgentSignatureStore(it).matching(representative,invoiceDigits(repCode))!=null}?:false}.getOrDefault(false)
        }else false
    }


    fun go(next:Int){
        val target=CashOnboardingPolicy.resumeStep(next,AppCoreInstallation.enabled(activity),GoogleAccountSession.verifiedForAccess(activity))
        if(target==CashOnboardingPolicy.REPRESENTATIVE&&step!=target){
            representative=CashOnboardingPrefs.representativeName(activity)
            repCode=CashOnboardingPrefs.representativeCode(activity).let{if(isInvoiceDigits(it))invoiceDigits(it) else ""}
        }
        step=target
        CashOnboardingPrefs.step(activity,target)
        message=if(target!=next&&target==CashOnboardingPolicy.ACCOUNT)"سجّل الدخول بحساب Google للمتابعة." else ""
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
            account=GoogleAccountSession.current(activity).takeIf{GoogleAccountSession.verifiedForAccess(activity)};linked=CashSyncPrefs.linked(activity);retryRequired=GoogleAccountSession.registryRetryRequired(activity)
            if(AppCoreInstallation.consent(activity)&&!AppCoreInstallation.androidPermissionGranted(activity))AppCoreInstallation.refresh(activity,true)
            if(step!=CashOnboardingPolicy.NOTIFICATIONS&&!AppCoreInstallation.enabled(activity)){
                go(CashOnboardingPolicy.NOTIFICATIONS)
                message="فعّل الإشعارات أولًا للمتابعة."
            }
            if(step==CashOnboardingPolicy.REPRESENTATIVE&&!GoogleAccountSession.verifiedForAccess(activity))go(CashOnboardingPolicy.ACCOUNT)
            // Recheck on actual return from Settings; never infer a grant from the button press.
            if(settingsPending&&step==CashOnboardingPolicy.NOTIFICATIONS&&AppCoreInstallation.androidPermissionGranted(activity)){
                settingsPending=false
                activateNotifications()
            }
        }
    }

    fun signIn(expectedEmail:String?=null){
        busy=true;message=""
        scope.launch{
            try{
                val signed=GoogleAccountSession.signIn(activity,expectedEmail)
                account=signed.account.takeIf{GoogleAccountSession.verifiedForAccess(activity)};linked=CashSyncPrefs.linked(activity)
                if(account==null){message="تعذر التحقق من حساب Google. حاول مرة أخرى.";return@launch}
                representative=CashOnboardingPrefs.representativeName(activity);repCode=CashOnboardingPrefs.representativeCode(activity)
                message=if(signed.complete)"تم تسجيل الدخول إلى حسابك." else "تم تسجيل الدخول، لكن لم يكتمل الاتصال. يمكنك المحاولة لاحقًا."
            }catch(e:CancellationException){throw e}
            catch(_:androidx.credentials.exceptions.GetCredentialCancellationException){message="تم إلغاء تسجيل الدخول. تسجيل الدخول مطلوب للمتابعة."}
            catch(_:Exception){message="تعذر تسجيل الدخول الآن. اتصل بالإنترنت وحاول مرة أخرى."}
            finally{retryRequired=GoogleAccountSession.registryRetryRequired(activity);busy=false}
        }
    }

    val driveSession=remember(activity){GoogleDriveSession(activity)}
    fun finishDriveLink(token:String){
        val selected=GoogleAccountSession.current(activity)
        val expected=requestedDriveUid
        if(selected==null||selected.uid!=expected){busy=false;requestedDriveUid=null;message="الحساب غير مطابق. حاول مرة أخرى.";return}
        val workspace=CashVault.openOrNull(activity)?:run{busy=false;requestedDriveUid=null;return}
        busy=true
        scope.launch{
            try{
                withContext(Dispatchers.IO){
                    // Same verified link and sync participants used by CashStoragePanel.
                    CashSyncPrefs.link(workspace,selected)
                    try{
                        DriveSyncStore(workspace,selected,token).verifyAccount()
                        CashSyncPrefs.auto(workspace,true)
                    }catch(e:Exception){
                        if(CashVault.valid(workspace)&&CashSyncPrefs.uid(workspace)==selected.uid)CashSyncPrefs.unlink(workspace)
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

    // Require a license before allowing entry to the representative step, image
    // storage, or any account-specific setup. Manual activation uses the same gate.
    if(canVerify&&licensePhase==CashLoginLicensePhase.BLOCKED){
        CashLicenseAccessScreen(activity){
            account=GoogleAccountSession.current(activity).takeIf{GoogleAccountSession.verifiedForAccess(activity)}
            if(account==null){
                pendingSignature=null;go(CashOnboardingPolicy.ACCOUNT)
            }else if(CashLicenseRuntime.active(activity)){
                licensePhase=CashLoginLicensePhase.ALLOWED
                CashSyncPrefs.schedule(activity)
            }
        }
        return
    }
    if(canVerify&&(licensePhase==CashLoginLicensePhase.CHECKING||licensePhase==CashLoginLicensePhase.VERIFIED||licensePhase==CashLoginLicensePhase.IDLE)){
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter){
            Image(painterResource(R.drawable.ct_mark),"CashTracker",Modifier.padding(top=48.dp).size(72.dp))
        }
        CashLicenseLoginCheckDialog(licensePhase==CashLoginLicensePhase.VERIFIED,trialInfo)
        return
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
                if(step>0)CashBackButton({go(step-1)},enabled=!busy)
                Image(painterResource(R.drawable.ct_mark),null,Modifier.size(48.dp))
                Column(Modifier.weight(1f)){
                    Text("CashTracker",style=MaterialTheme.typography.titleLarge)
                    Text("إعداد لمرة واحدة · ${step+1} من 3",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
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
                            Text("تسجيل الدخول",style=MaterialTheme.typography.headlineMedium)
                            val signed=account
                            if(signed==null){
                                Text("سجّل الدخول بحساب Google للمتابعة. ربط Google Drive والمزامنة اختياريان.")
                                if(CashVault.hasUnclaimedLegacy(activity))Text("توجد بيانات قديمة محفوظة لم يتم ربطها بحساب موثّق. لن تُنقل تلقائيًا إلى حساب جديد.",style=MaterialTheme.typography.bodySmall)
                                Button(enabled=!busy,onClick={signIn()},modifier=Modifier.fillMaxWidth()){Text("تسجيل الدخول باستخدام Google")}
                            }else{
                                DetailLine("الحساب",signed.email)
                                if(CashAccountSignInPolicy.showRetry(true,retryRequired,busy))
                                    OutlinedButton(onClick={signIn(signed.email)},modifier=Modifier.fillMaxWidth()){Text("تأكيد الحساب")}
                                if(linked){
                                    Text("Google Drive مرتبط. المزامنة مستقلة عن حساب التطبيق.")
                                    Button(enabled=!busy,onClick={go(CashOnboardingPolicy.REPRESENTATIVE)},modifier=Modifier.fillMaxWidth()){Text("متابعة")}
                                }else{
                                    Text("يمكنك اختيار مزامنة سجلاتك مع Google Drive. ستظل بياناتك المحلية محفوظة إن تخطيت هذه الخطوة.")
                                    Button(enabled=!busy,onClick={confirmDrive=true},modifier=Modifier.fillMaxWidth()){Text("ربط Google Drive والمزامنة")}
                                    TextButton(enabled=!busy,onClick={go(CashOnboardingPolicy.REPRESENTATIVE)},modifier=Modifier.fillMaxWidth()){Text("متابعة بدون مزامنة")}
                                }
                            }
                        }
                        else->{
                            CashIconTile(R.drawable.ht_people)
                            Text("بيانات المندوب",style=MaterialTheme.typography.headlineMedium)
                            Text("تُستخدم تلقائيًا عند إنشاء كشف تحصيل جديد. يمكنك تعديلها من إعدادات التطبيق لاحقًا.")
                            OutlinedTextField(representative,{representative=it},label={Text("اسم المندوب")},
                                modifier=Modifier.fillMaxWidth().testTag("welcome-agent-name").cashEnter(nextRepCode),singleLine=true,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Next),keyboardActions=cashKeyboardActions(nextRepCode))
                            OutlinedTextField(repCode,{repCode=invoiceDigits(it)},label={Text("كود المندوب")},
                                modifier=Modifier.fillMaxWidth().testTag("welcome-agent-code").focusRequester(repCodeFocus).cashEnter(finishInput),singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done),keyboardActions=cashKeyboardActions(finishInput))
                            Text("التوقيع الشخصي (اختياري)",style=MaterialTheme.typography.titleSmall)
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                OutlinedButton(onClick={
                                    signaturePickerEpoch=GoogleAccountSession.vaultSessionEpoch(activity)
                                    runCatching{chooseSignature.launch(arrayOf("image/png","image/jpeg","image/webp"))}
                                        .onFailure{signaturePickerEpoch=null;message="تعذر فتح الصور."}
                                },enabled=!busy&&!signatureBusy&&licensePhase==CashLoginLicensePhase.ALLOWED,modifier=Modifier.weight(1f)){
                                    Text(if(pendingSignature!=null||existingSignature)"تغيير الصورة" else "اختيار صورة التوقيع")
                                }
                                if(pendingSignature!=null)TextButton(onClick={pendingSignature=null},enabled=!signatureBusy){Text("إلغاء الاختيار")}
                            }
                            if(pendingSignature!=null)Text("تم اختيار صورة التوقيع",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
                            else if(existingSignature)Text("التوقيع المحفوظ موجود على الجهاز",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
                            else Text("يمكنك إضافته لاحقًا من الإعدادات.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            if(signatureBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
                            Button(enabled=representative.isNotBlank()&&isInvoiceDigits(repCode)&&!busy&&!signatureBusy,
                                modifier=Modifier.fillMaxWidth(),onClick={
                                    if(!AppCoreInstallation.enabled(activity)){
                                        go(CashOnboardingPolicy.NOTIFICATIONS);message="فعّل الإشعارات أولًا للمتابعة."
                                    }else if(!GoogleAccountSession.verifiedForAccess(activity)){
                                        go(CashOnboardingPolicy.ACCOUNT);message="سجّل الدخول بحساب Google للمتابعة."
                                    }else{
                                        val chosen=pendingSignature;val name=representative.trim();val normalizedCode=invoiceDigits(repCode)
                                        val epoch=GoogleAccountSession.vaultSessionEpoch(activity)
                                        signatureBusy=true
                                        scope.launch{
                                            try{
                                                if(epoch==null||!withContext(Dispatchers.IO){CashLicenseRuntime.active(activity)}){
                                                    licensePhase=CashLoginLicensePhase.BLOCKED
                                                    return@launch
                                                }
                                                if(chosen!=null)withContext(Dispatchers.IO){
                                                    check(GoogleAccountSession.vaultSessionEpoch(activity)==epoch)
                                                    val workspace=checkNotNull(CashVault.openOrNull(activity))
                                                    AgentSignatureStore(workspace).save(name,normalizedCode,android.net.Uri.parse(chosen))
                                                }
                                                if(GoogleAccountSession.vaultSessionEpoch(activity)==epoch&&CashOnboardingPrefs.finish(activity,name,normalizedCode)){
                                                    pendingSignature=null;onComplete()
                                                }else message="تعذر حفظ بيانات المندوب. حاول مرة أخرى."
                                            }catch(e:CancellationException){throw e}
                                            catch(_:Exception){message="تعذر حفظ صورة التوقيع. اختر صورة أخرى أو ألغِ الاختيار للمتابعة."}
                                            finally{signatureBusy=false}
                                        }
                                    }
                                }){Text(if(signatureBusy)"جارٍ الحفظ…" else "ابدأ استخدام CashTracker")}
                        }
                    }
                    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                    if(message.isNotBlank())Text(message,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if(confirmDrive&&account!=null)AlertDialog(onDismissRequest={confirmDrive=false},
        title={Text("ربط Google Drive والمزامنة؟")},
        text={Text("قد تُرفع بيانات التحصيل والعملاء والمرفقات المحفوظة إلى حساب "+account?.email+". كلمة سر المزامنة اختيارية، ولن تُستبدل البيانات المتعارضة تلقائيًا.")},
        confirmButton={TextButton(onClick={confirmDrive=false;requestDrive()}){Text("موافق، ربط ومزامنة")}},
        dismissButton={TextButton(onClick={confirmDrive=false}){Text("إلغاء")}})
}

