package com.cashtracker.app

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Adapter for the existing FCM service, notification channel and verified release client.
 * No scheduler, secondary service, network-supplied presentation or installation action. */
internal object UpdateNoticeCenter {
    const val OPEN="com.cashtracker.app.OPEN_UPDATE_V2"
    private const val CODE="ct_update_build"
    private const val TAG="cashtracker.update.v2"
    private const val ID=42017
    private val events=MutableSharedFlow<Long>(extraBufferCapacity=8)
    val foregroundEvents=events.asSharedFlow()
    private fun prefs(c:Context)=c.getSharedPreferences("ct_update_notice_v2",Context.MODE_PRIVATE)
    private fun manager(c:Context)=c.getSystemService(NotificationManager::class.java)
    private fun allowed(c:Context):Boolean{
        val channel=manager(c).getNotificationChannel(AppCoreInstallation.NOTIFICATION_CHANNEL)
        return UpdateNoticeContract.canPost(AppCoreInstallation.enabled(c),channel?.importance!=NotificationManager.IMPORTANCE_NONE)
    }
    private fun seen(c:Context)=prefs(c).getStringSet("seen",emptySet()).orEmpty().mapNotNull{it.toLongOrNull()}.toSet()
    private fun active(c:Context)=prefs(c).getLong("active",0L)
    @Synchronized fun clear(c:Context){
        manager(c).cancel(TAG,ID)
        prefs(c).edit().remove("active").commit()
    }
    @Synchronized fun cleanupInstalled(c:Context){
        val installed=BuildConfig.VERSION_CODE.toLong()
        if(active(c) in 1..installed||!allowed(c))clear(c)
        val old=seen(c);val keep=old.filter{UpdateNoticeContract.newer(it,installed)}.toSet()
        if(old!=keep)prefs(c).edit().putStringSet("seen",keep.map{it.toString()}.toSet()).commit()
    }
    @Synchronized fun reconcile(c:Context,current:UpdateClient.Published?){
        cleanupInstalled(c)
        // Ignore a late response older than a policy already reconciled in this process.
        val p=prefs(c)
        if(current!=null){
            if(current.revision<p.getLong("revision",0))return
            p.edit().putLong("revision",current.revision).commit()
        }
        if(UpdateNoticeContract.stale(active(c),current?.release,BuildConfig.VERSION_CODE.toLong(),System.currentTimeMillis()))clear(c)
    }
    /** Only a known active notification needs an extra resume-time lookup if the normal
     * foreground UI check is throttled. Transport failure is not proof of a stopped policy. */
    fun reconcileLive(c:Context){
        cleanupInstalled(c)
        if(active(c)==0L)return
        runCatching{reconcile(c,UpdateClient(c.applicationContext).checkForNotice())}
    }
    @Synchronized fun postVerified(c:Context,current:UpdateClient.Published):Boolean{
        val p=prefs(c)
        if(current.revision<p.getLong("revision",0))return false
        reconcile(c,current)
        val code=current.release.versionCode
        val installed=BuildConfig.VERSION_CODE.toLong()
        if(!UpdateNoticeContract.matches(code,current.release,installed,System.currentTimeMillis()))return false
        CashNoticeInbox.add(c, "update_"+code, "تحديث جديد لـ CashTracker", "الإصدار "+current.version+" متاح. "+current.notes.take(300), true)
        if(!allowed(c))return false
        val old=seen(c)
        val next=UpdateNoticeContract.remember(old,code,installed)?:return false
        AppCoreInstallation.createChannel(c)
        if(!allowed(c))return false
        val arabic=true
        val title=if(arabic)"تحديث جديد لـ CashTracker" else "CashTracker update available"
        val body=if(arabic)"الإصدار ${current.version} متاح. اضغط لعرض التفاصيل والتحديث." else "Version ${current.version} is available. Tap for details and update."
        val open=Intent(c,MainActivity::class.java).setAction(OPEN)
            .setData(Uri.parse("cashtracker://update/"+code)).putExtra(CODE,code)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending=PendingIntent.getActivity(c,ID,open,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notice=NotificationCompat.Builder(c,AppCoreInstallation.NOTIFICATION_CHANNEL)
            .setSmallIcon(R.drawable.ct_notification).setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body)).setAutoCancel(true)
            .setOnlyAlertOnce(true).setContentIntent(pending).build()
        // Journal first for durable dedup. Roll back if Android rejects posting.
        if(!p.edit().putStringSet("seen",next.map{it.toString()}.toSet()).putLong("active",code).commit())return false
        if(!allowed(c)){clear(c);p.edit().putStringSet("seen",old.map{it.toString()}.toSet()).commit();return false}
        return try{NotificationManagerCompat.from(c).notify(TAG,ID,notice);true}
        catch(_:SecurityException){clear(c);p.edit().putStringSet("seen",old.map{it.toString()}.toSet()).commit();false}
    }
    fun receive(c:Context,data:Map<String,String>){
        if(!allowed(c))return
        val code=UpdateNoticeContract.parse(data,BuildConfig.VERSION_CODE.toLong())?:return
        // Even a duplicate payload is revalidated so a stopped policy removes a stale notice.
        val current=try{UpdateClient(c.applicationContext).checkForNotice()}catch(_:Exception){return}
        reconcile(c,current)
        if(current==null||!UpdateNoticeContract.matches(code,current.release,BuildConfig.VERSION_CODE.toLong(),System.currentTimeMillis()))return
        if(runCatching{postVerified(c,current)}.getOrDefault(false))events.tryEmit(code)
    }
    @Synchronized fun tapCode(c:Context,intent:Intent?):Long?{
        if(intent?.action!=OPEN)return null
        val code=intent.getLongExtra(CODE,0L)
        // Exported launcher accepts only a locally journaled notice; the policy is still rechecked.
        if(!allowed(c)||!UpdateNoticeContract.newer(code,BuildConfig.VERSION_CODE.toLong())||code !in seen(c))return null
        if(intent.data?.toString()!="cashtracker://update/"+code)return null
        if(active(c)==code)clear(c)
        return code
    }
}
