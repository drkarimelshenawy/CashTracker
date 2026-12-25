package com.cashtracker.app

import android.content.Context
import android.net.ConnectivityManager
import androidx.work.*
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object CashUpdatePreferences {
    private fun prefs(c:Context)=c.getSharedPreferences("ct_update_preferences",Context.MODE_PRIVATE)
    fun autoCheck(c:Context)=prefs(c).getBoolean("check",true)
    fun autoDownload(c:Context)=prefs(c).getBoolean("download",false)
    fun wifiOnly(c:Context)=prefs(c).getBoolean("wifi",true)
    fun wifiAllowed(c:Context)=!wifiOnly(c)||!c.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
    fun set(c:Context,key:String,value:Boolean){prefs(c).edit().putBoolean(key,value).apply();schedule(c)}
    fun schedule(c:Context){
        val wm=WorkManager.getInstance(c)
        if(!autoCheck(c)){wm.cancelUniqueWork("ct_update_check");return}
        val req=PeriodicWorkRequestBuilder<CashUpdateWorker>(6,TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        wm.enqueueUniquePeriodicWork("ct_update_check",ExistingPeriodicWorkPolicy.KEEP,req)
    }
}
class CashUpdateWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result=withContext(Dispatchers.IO){
        if(!CashUpdatePreferences.autoCheck(applicationContext))return@withContext Result.success()
        try{
            val policy=UpdateClient(applicationContext).check()
            UpdateNoticeCenter.reconcile(applicationContext,policy)
            if(policy!=null)UpdateNoticeCenter.postVerified(applicationContext,policy,popup=true)
            Result.success()
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:java.io.IOException){if(runAttemptCount<3)Result.retry() else Result.success()}
        catch(_:Exception){Result.success()}
    }
}
