package com.cashtracker.app
import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.security.KeyStore

internal object CashSyncPrefs {
    private fun p(c:Context)=CashVault.preferences(c,"ct_smart_storage_v1")
    fun uid(c:Context)=p(c).getString("uid","").orEmpty()
    fun linked(c:Context)=CashVault.valid(c)&&GoogleAccountSession.verifiedForAccess(c)&&uid(c).isNotBlank()&&GoogleAccountSession.current(c)?.uid==uid(c)
    fun automatic(c:Context)=linked(c)&&p(c).getBoolean("auto",false)
    fun localAuto(c:Context)=CashVault.valid(c)&&GoogleAccountSession.verifiedForAccess(c)&&p(c).getBoolean("localAuto",false)
    fun pdfEnabled(c:Context)=linked(c)&&p(c).getBoolean("pdfAuto",false)
    fun pdfReceipts(c:Context)=pdfEnabled(c)&&p(c).getBoolean("pdfReceipts",false)
    fun pdfEnabled(c:Context,on:Boolean){
        check(!on||linked(c))
        val edit=p(c).edit().putBoolean("pdfAuto",on)
        if(!on)edit.putBoolean("pdfReceipts",false)
        if(on)edit.putString("pdfState:"+uid(c),"pending")
        check(edit.commit());if(on)queue(c)
    }
    fun pdfReceipts(c:Context,on:Boolean){
        check(!on||pdfEnabled(c));check(p(c).edit().putBoolean("pdfReceipts",on).putString("pdfState:"+uid(c),"pending").commit());queue(c)
    }
    fun pdfState(c:Context)=p(c).getString("pdfState:"+uid(c),"").orEmpty()
    fun pdfState(c:Context,uid:String,state:String){p(c).edit().putString("pdfState:"+uid,state).apply()}
    fun pdfCount(c:Context)=p(c).getInt("pdfCount:"+uid(c),0)
    fun pdfCount(c:Context,uid:String,count:Int){p(c).edit().putInt("pdfCount:"+uid,count).apply()}
    // A pre-generated Drive ID is persisted before the first create, so a lost
    // response and process restart cannot create a second file for the same sheet.
    fun pendingPdfId(c:Context,uid:String,sheet:String)=p(c).getString("pdfPending:$uid:$sheet",null)
    fun pendingPdfId(c:Context,uid:String,sheet:String,id:String){
        check(CashPdfExportPolicy.validSheetId(sheet))
        check(p(c).edit().putString("pdfPending:$uid:$sheet",id).commit())
    }
    fun clearPendingPdfId(c:Context,uid:String,sheet:String){
        if(p(c).contains("pdfPending:$uid:$sheet"))check(p(c).edit().remove("pdfPending:$uid:$sheet").commit())
    }
    fun link(c:Context,a:GoogleAccountSession.Account){
        check(GoogleAccountSession.current(c)?.uid==a.uid)
        val sameLink=uid(c)==a.uid
        val edit=p(c).edit().putString("uid",a.uid).putBoolean("auto",false)
        if(!sameLink)edit.putBoolean("pdfAuto",false).putBoolean("pdfReceipts",false)
        check(edit.commit());schedule(c)
    }
    fun unlink(c:Context){p(c).edit().remove("uid").putBoolean("auto",false).putBoolean("pdfAuto",false).putBoolean("pdfReceipts",false).commit();schedule(c)}
    fun auto(c:Context,on:Boolean){check(!on||linked(c));p(c).edit().putBoolean("auto",on).commit();schedule(c);if(on)queue(c)}
    fun localAuto(c:Context,on:Boolean){p(c).edit().putBoolean("localAuto",on).commit();schedule(c)}
    fun state(c:Context)=p(c).getString("state:"+uid(c),"").orEmpty()
    fun state(c:Context,uid:String,state:String){p(c).edit().putString("state:"+uid,state).apply()}
    fun time(c:Context)=p(c).getLong("time:"+uid(c),0L)
    data class Baseline(val revision:String,val hash:String)
    fun baseline(c:Context,uid:String):Baseline?{
        val rev=p(c).getString("rev:"+uid,null)?:return null
        val hash=p(c).getString("hash:"+uid,null)?:return null
        return Baseline(rev,hash)
    }
    fun synced(c:Context,uid:String,rev:String,hash:String){check(p(c).edit().putString("rev:"+uid,rev).putString("hash:"+uid,hash).putString("state:"+uid,"synced").putLong("time:"+uid,System.currentTimeMillis()).commit())}
    fun device(c:Context):String=synchronized(this){p(c).getString("device",null)?:java.util.UUID.randomUUID().toString().also{check(p(c).edit().putString("device",it).commit())}}
    private fun workKey(kind:String,key:String)=kind+"_"+key
    internal const val WORK_OWNER="vault_owner"
    private fun workData(scope:CashVaultContext)=workDataOf(WORK_OWNER to scope.ownerKey)
    fun pauseForAccountSwitch(c:Context){
        val wm=WorkManager.getInstance(c)
        listOf("ct_smart_sync","ct_smart_pending","ct_local_daily").forEach{wm.cancelUniqueWork(it)}
        val key=CashVault.openOrNull(c)?.ownerKey?:return
        listOf("ct_smart_sync","ct_smart_pending","ct_local_daily").forEach{wm.cancelUniqueWork(workKey(it,key))}
    }
    fun schedule(c:Context){
        val wm=WorkManager.getInstance(c)
        // Retire unscoped jobs from previous versions. Never let a job queued
        // by account A automatically operate on account B after a switch.
        listOf("ct_smart_sync","ct_smart_pending","ct_local_daily").forEach{wm.cancelUniqueWork(it)}
        val scope=CashVault.openOrNull(c)?:return
        if(!CashLicenseRuntime.active(c)){pauseForAccountSwitch(c);return}
        val sync=workKey("ct_smart_sync",scope.ownerKey)
        val pending=workKey("ct_smart_pending",scope.ownerKey)
        val daily=workKey("ct_local_daily",scope.ownerKey)
        if(automatic(scope))wm.enqueueUniquePeriodicWork(sync,ExistingPeriodicWorkPolicy.KEEP,PeriodicWorkRequestBuilder<CashSyncWorker>(15,TimeUnit.MINUTES).setInputData(workData(scope)).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
        else {wm.cancelUniqueWork(sync);wm.cancelUniqueWork(pending)}
        if(localAuto(scope))wm.enqueueUniquePeriodicWork(daily,ExistingPeriodicWorkPolicy.KEEP,PeriodicWorkRequestBuilder<CashLocalBackupWorker>(24,TimeUnit.HOURS).setInputData(workData(scope)).build()) else wm.cancelUniqueWork(daily)
    }
    fun queue(c:Context){
        if(!CashLicenseRuntime.active(c))return
        val scope=CashVault.openOrNull(c)?:return
        if(automatic(scope))WorkManager.getInstance(c).enqueueUniqueWork(workKey("ct_smart_pending",scope.ownerKey),ExistingWorkPolicy.KEEP,OneTimeWorkRequestBuilder<CashSyncWorker>().setInputData(workData(scope)).setInitialDelay(30,TimeUnit.SECONDS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }
    private fun key():SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey("ct_sync_key",null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder("ct_sync_key",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun passwordSet(c:Context)=p(c).contains("password:"+uid(c))
    @Synchronized fun password(c:Context,uid:String):String?{
        val value=p(c).getString("password:"+uid,null)?:return null
        val b=Base64.decode(value,Base64.NO_WRAP)
        return Cipher.getInstance("AES/GCM/NoPadding").run{init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,b.copyOfRange(0,12)));doFinal(b.copyOfRange(12,b.size)).toString(Charsets.UTF_8)}
    }
    @Synchronized fun setPassword(c:Context,value:String){
        val id=uid(c);check(linked(c))
        if(value.isEmpty()){check(p(c).edit().remove("password:"+id).commit());return}
        require(value.length>=8)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.ENCRYPT_MODE,key())}
        val b=cipher.iv+cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        check(p(c).edit().putString("password:"+id,Base64.encodeToString(b,Base64.NO_WRAP)).commit())
    }
}
