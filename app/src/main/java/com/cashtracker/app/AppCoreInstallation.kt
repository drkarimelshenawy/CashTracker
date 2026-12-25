package com.cashtracker.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay

/** Minimal AppCore-only anonymous installation. No business data, analytics or hardware identifiers.
 * Activation requires the specifically provisioned CashTracker Firebase Android configuration. */
object AppCoreInstallation {
    private val executor=Executors.newSingleThreadExecutor()
    private val busy=AtomicBoolean(false)
    private val refreshAgain=AtomicBoolean(false)
    private val refreshLock=Any()
    @Volatile private var lastAttempt=-600000L
    private var lastEffectivePermission:Boolean?=null
    private const val topic="appcore_v2_cashtracker_android"
    internal const val NOTIFICATION_CHANNEL="ct_updates_v2"
    private fun prefs(c:Context)=c.getSharedPreferences("ct_appcore_installation",Context.MODE_PRIVATE)
    fun configured():Boolean=runCatching{
        FirebaseApp.getInstance().options.let{it.projectId=="appcore-2026"&&it.applicationId==CASH_FIREBASE_APP}
    }.getOrDefault(false)
    fun consent(c:Context)=prefs(c).getBoolean("notifications",false)
    fun enabled(c:Context)=consent(c)&&NotificationManagerCompat.from(c).areNotificationsEnabled()&&
        (Build.VERSION.SDK_INT<33||ContextCompat.checkSelfPermission(c,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)
    fun status(c:Context)=prefs(c).getString("registration","").orEmpty()
    fun notificationStatus(c:Context)=prefs(c).getString("push","").orEmpty()
    @Synchronized fun setConsent(c:Context,value:Boolean){
        check(prefs(c).edit().putBoolean("notifications",value).commit())
        if(!value){c.getSystemService(NotificationManager::class.java).cancelAll();UpdateNoticeCenter.clear(c);CashNoticeInbox.clearPendingPopup(c)}
        refresh(c,true)
    }
    fun refresh(context:Context,force:Boolean=false){
        if(!configured())return
        if(!consent(context) && prefs(context).getString("uid","").isNullOrEmpty() && !prefs(context).getBoolean("updateTopicPending",false))return
        val now=SystemClock.elapsedRealtime()
        val effectivePermission=enabled(context)
        if(!effectivePermission){UpdateNoticeCenter.clear(context);CashNoticeInbox.clearPendingPopup(context)}
        synchronized(refreshLock){
            // A system permission change must bypass the ordinary foreground throttle.
            val permissionChanged=lastEffectivePermission!=effectivePermission
            if(!force&&!permissionChanged&&now-lastAttempt<300000L)return
            if(!busy.compareAndSet(false,true)){if(force||permissionChanged)refreshAgain.set(true);return}
            lastAttempt=now
            lastEffectivePermission=effectivePermission
        }
        val c=context.applicationContext
        executor.execute{
            try{
                // Opt-out is independent of registry success.
                if(!enabled(c))syncUpdateTopic(c)
                val app=FirebaseApp.getInstance()
                val auth=FirebaseAuth.getInstance(app)
                val user=auth.currentUser?:Tasks.await(auth.signInAnonymously(),20,TimeUnit.SECONDS).user
                require(user!=null&&user.isAnonymous)
                val db=FirebaseFirestore.getInstance(app)
                val p=prefs(c)
                val time=System.currentTimeMillis()
                val previous=p.getLong("registeredAt",0)
                if(p.getString("uid","")!=user.uid||p.getInt("registeredVersion",0)!=BuildConfig.VERSION_CODE||time<previous||time-previous>=3660000L){
                    try{
                        Tasks.await(db.collection("registeredDevices").document("cashtracker").collection("items").document(user.uid)
                            .set(mapOf("platform" to "android","versionCode" to BuildConfig.VERSION_CODE,"lastSeen" to FieldValue.serverTimestamp())),20,TimeUnit.SECONDS)
                        p.edit().putString("uid",user.uid).putInt("registeredVersion",BuildConfig.VERSION_CODE).putLong("registeredAt",time).putString("registration","accepted").apply()
                    }catch(e:Exception){p.edit().putString("registration","pending").apply()}
                }
                // Registration above is never conditional on notification permission.
                val messaging=FirebaseMessaging.getInstance()
                val push=db.collection("cashtrackerPushSubscriptions").document(user.uid)
                val old=p.getInt("subscribedVersion",0)
                try{
                    if(old>0&&(old!=BuildConfig.VERSION_CODE||!enabled(c)))Tasks.await(messaging.unsubscribeFromTopic(topic+"_v"+old),20,TimeUnit.SECONDS)
                    if(enabled(c)){
                        createChannel(c)
                        messaging.isAutoInitEnabled=true
                        val token=Tasks.await(messaging.token,20,TimeUnit.SECONDS)
                        require(token.length in 20..4096)
                        if(!enabled(c))throw IllegalStateException("Consent changed")
                        // Journal the version before subscription: opt-out can clean up even after a partial failure.
                        check(p.edit().putInt("subscribedVersion",BuildConfig.VERSION_CODE).commit())
                        Tasks.await(messaging.subscribeToTopic(topic+"_all"),20,TimeUnit.SECONDS)
                        Tasks.await(messaging.subscribeToTopic(topic+"_v"+BuildConfig.VERSION_CODE),20,TimeUnit.SECONDS)
                        if(!enabled(c))throw IllegalStateException("Consent changed")
                        Tasks.await(push.set(mapOf("platform" to "android","versionCode" to BuildConfig.VERSION_CODE,"token" to token,"updatedAt" to FieldValue.serverTimestamp())),20,TimeUnit.SECONDS)
                        p.edit().putString("push","accepted").apply()
                    }else{
                        messaging.isAutoInitEnabled=false
                        if(old>0||p.getString("push","").orEmpty() in setOf("accepted","pending")){
                            Tasks.await(messaging.unsubscribeFromTopic(topic+"_all"),20,TimeUnit.SECONDS)
                            Tasks.await(messaging.unsubscribeFromTopic(topic+"_v"+BuildConfig.VERSION_CODE),20,TimeUnit.SECONDS)
                            Tasks.await(push.delete(),20,TimeUnit.SECONDS)
                            // Disable auto-init first; invalidate the old token after removing the opt-in subscription.
                            Tasks.await(messaging.deleteToken(),20,TimeUnit.SECONDS)
                        }
                        p.edit().remove("subscribedVersion").putString("push","disabled").apply()
                    }
                }catch(e:Exception){p.edit().putString("push","pending").apply()}
            }catch(e:Exception){prefs(c).edit().putString("registration","pending").apply()}
            finally{
                // Subscribe after ordinary registration; failure cannot block ordinary push work.
                if(enabled(c))syncUpdateTopic(c)
                val again=synchronized(refreshLock){busy.set(false);refreshAgain.getAndSet(false)}
                if(again)refresh(c,true)
            }
        }
    }
    private fun syncUpdateTopic(c:Context){
        val p=prefs(c)
        try{
            val messaging=FirebaseMessaging.getInstance()
            if(enabled(c)){
                createChannel(c)
                messaging.isAutoInitEnabled=true
                check(p.edit().putBoolean("updateTopicPending",true).commit())
                Tasks.await(messaging.subscribeToTopic(UpdateNoticeContract.TOPIC),20,TimeUnit.SECONDS)
                if(!enabled(c)){
                    Tasks.await(messaging.unsubscribeFromTopic(UpdateNoticeContract.TOPIC),20,TimeUnit.SECONDS)
                    p.edit().remove("updateTopicPending").apply()
                }
            }else if(p.getBoolean("updateTopicPending",false)){
                messaging.isAutoInitEnabled=false
                Tasks.await(messaging.unsubscribeFromTopic(UpdateNoticeContract.TOPIC),20,TimeUnit.SECONDS)
                p.edit().remove("updateTopicPending").apply()
            }
        }catch(_:Exception){/* Retry on existing refresh/token/resume path; never block ordinary messages. */}
    }
    internal fun createChannel(c:Context){
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(NOTIFICATION_CHANNEL,"CashTracker — Updates & News",NotificationManager.IMPORTANCE_DEFAULT))
    }
    @Synchronized fun receive(c:Context,message:RemoteMessage){
        if(!configured()||!enabled(c))return
        val notice=NotificationContract.parse(message.data,BuildConfig.VERSION_CODE)?:return
        val (id,title,body)=notice
        val p=prefs(c)
        val prior=runCatching{val a=org.json.JSONArray(p.getString("seenOrdered","[]"));List(a.length()){a.getString(it)}}.getOrDefault(emptyList())
        val legacy=p.getStringSet("seen",emptySet()).orEmpty().sorted()
        val next=NotificationContract.remember((legacy+prior).distinct(),id)?:return
        if(!p.edit().putString("seenOrdered",org.json.JSONArray(next).toString()).remove("seen").commit())return
        // Journal delivery before adding the eligible popup, preventing replay even if the inbox rolled over.
        if(!enabled(c))return
        CashNoticeInbox.add(c,id,title,body,false)
        createChannel(c)
        val open=PendingIntent.getActivity(c,id.hashCode(),Intent(c,MainActivity::class.java).setAction(CashNoticeInbox.OPEN),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n=NotificationCompat.Builder(c,NOTIFICATION_CHANNEL).setSmallIcon(R.drawable.ct_notification).setContentTitle(title).setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body)).setAutoCancel(true).setContentIntent(open).build()
        // Consent can change while validating or journaling a message.
        if(enabled(c))try{NotificationManagerCompat.from(c).notify(id.hashCode(),n)}catch(_:SecurityException){}
    }
}
class CashMessagingService:FirebaseMessagingService(){
    override fun onNewToken(token:String){AppCoreInstallation.refresh(applicationContext,true)}
    override fun onMessageReceived(message:RemoteMessage){
        if(message.data["type"]==UpdateNoticeContract.TYPE)runCatching{UpdateNoticeCenter.receive(applicationContext,message.data)}
        else AppCoreInstallation.receive(applicationContext,message)
    }
}
@Composable fun AppCoreNotificationSettings(ar:Boolean){
    val c=LocalContext.current
    fun tr(a:String,b:String)=if(ar)a else b
    var on by remember{mutableStateOf(AppCoreInstallation.consent(c))}
    var registration by remember{mutableStateOf(AppCoreInstallation.status(c))}
    var push by remember{mutableStateOf(AppCoreInstallation.notificationStatus(c))}
    var effective by remember{mutableStateOf(AppCoreInstallation.enabled(c))}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        on=granted;AppCoreInstallation.setConsent(c,granted)
    }
    LaunchedEffect(Unit){while(true){on=AppCoreInstallation.consent(c);effective=AppCoreInstallation.enabled(c);registration=AppCoreInstallation.status(c);push=AppCoreInstallation.notificationStatus(c);delay(1500)}}
    OutlinedCard(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp)){
        Text(tr("إشعارات التطبيق","App notifications"),style=MaterialTheme.typography.titleMedium)
        if(!AppCoreInstallation.configured())Text(tr("الإشعارات السحابية تحتاج تفعيل الربط مع AppCore. تنبيهات التحديث المحلية متاحة.","Cloud push needs AppCore setup. Local update alerts are available."))
        run {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                Text(tr("استقبال الإشعارات","Receive notifications"),Modifier.weight(1f))
                Switch(checked=on,onCheckedChange={value->
                    if(value&&Build.VERSION.SDK_INT>=33&&ContextCompat.checkSelfPermission(c,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else{on=value;AppCoreInstallation.setConsent(c,value)}
                })
            }
            if(on&&!effective){
                Text(tr("الإشعارات محظورة في إعدادات الهاتف.","Notifications are blocked in phone settings."),style=MaterialTheme.typography.bodySmall)
                TextButton(onClick={runCatching{c.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,c.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}}){Text(tr("فتح إعدادات الهاتف","Open phone settings"))}
            }
            Text(tr("حالة الإشعارات: ","Notification status: ")+when{
                !effective->tr("متوقفة على هذا الجهاز","Disabled on this device")
                !AppCoreInstallation.configured()->tr("التنبيهات المحلية مفعّلة","Local notifications enabled")
                push=="accepted"->tr("مفعّلة","Enabled")
                else->tr("في انتظار الاتصال","Awaiting connection")
            })
        }
    }}
}
