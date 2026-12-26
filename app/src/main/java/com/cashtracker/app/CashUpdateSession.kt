package com.cashtracker.app

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** Throttle foreground checks, not manual checks. No alarms, background schedules or push dependency. */
internal class UpdatePromptGate(private val interval:Long=3600000L){
    private var lastAutomatic:Long?=null
    fun allow(now:Long,manual:Boolean,busy:Boolean):Boolean{
        if(busy)return false
        if(manual)return true
        val last=lastAutomatic
        if(last!=null&&now>=last&&now-last<interval)return false
        lastAutomatic=now
        return true
    }
}

/** Activity-root session shared by the settings screen and both automatic/manual prompts.
 * Closing the dialog or navigating inside the app never cancels an active transfer.
 * Only the original v2 release client may download or validate an APK. */
internal class CashUpdateSession(private val activity:Activity,private val scope:CoroutineScope){
    enum class Stage{IDLE,CHECKING,AVAILABLE,DOWNLOADING,READY,VERIFYING_INSTALL,PERMISSION,INSTALLER,CANCELLED,ERROR,NONE,STOPPED,UNAVAILABLE}
    data class Transfer(val received:Long=0,val total:Long=0)
    private val engine=UpdateClient(activity.applicationContext)
    private val gate=UpdatePromptGate()
    private val bytes=MutableStateFlow(Transfer())
    val transfer=bytes.asStateFlow()
    var stage by mutableStateOf(Stage.IDLE);private set
    var release by mutableStateOf<UpdateClient.Published?>(null);private set
    var visible by mutableStateOf(false);private set
    var file by mutableStateOf<File?>(null);private set
    private var job:Job?=null
    val busy get()=stage in setOf(Stage.CHECKING,Stage.DOWNLOADING,Stage.VERIFYING_INSTALL)
    fun hide(){visible=false}
    fun reopen(){if(release!=null)visible=true}
    private fun dropFile(){file?.let{f->runCatching{f.delete();f.parentFile?.delete()}};file=null}
    fun check(manual:Boolean,expected:Long?=null){
        if(!manual && !CashUpdatePreferences.autoCheck(activity) && expected==null)return
        if(manual&&busy){reopen();return}
        if(!gate.allow(SystemClock.elapsedRealtime(),manual,busy))return
        // An automatic check must not interrupt a completed download or active prompt.
        if(!manual&&(visible||file!=null))return
        stage=Stage.CHECKING
        job=scope.launch{
            try{
                val current=withContext(Dispatchers.IO){
                    val policy=engine.check()
                    runCatching{UpdateNoticeCenter.reconcile(activity.applicationContext,policy)}
                    policy
                }
                val installed=engine.installedCode()
                val eligible=current!=null&&AppCoreContract.eligible(current.release,installed,System.currentTimeMillis(),engine.channel)&&
                    (expected==null||UpdateNoticeContract.matches(expected,current.release,installed,System.currentTimeMillis()))
                if(!eligible){
                    dropFile();release=null;visible=false
                    stage=if(current?.release?.stopped==true)Stage.STOPPED else Stage.NONE
                    return@launch
                }
                val next=requireNotNull(current)
                // Best effort only: cache upcoming exact-build metadata for an offline in-place upgrade.
                scope.launch(Dispatchers.IO){runCatching{PostUpdateStore(activity.applicationContext).fetch(next.release.versionCode)}}
                if(release!=next){dropFile();bytes.value=Transfer(0,next.release.size)}
                // Foreground detection also posts one system notification, as explicitly requested.
                // The same persisted build dedup is used by FCM reception and this UI path.
                withContext(Dispatchers.IO){runCatching{UpdateNoticeCenter.postVerified(activity.applicationContext,next)}}
                release=next
                stage=if(file?.isFile==true)Stage.READY else Stage.AVAILABLE
                // This update is already being presented in the update UI, so
                // do not also show its pending in-app toast after the dialog.
                CashNoticeInbox.dismissPendingUpdate(activity.applicationContext,next.release.versionCode)
                visible=true
                if(CashUpdatePreferences.autoDownload(activity) && CashUpdatePreferences.wifiAllowed(activity) && file==null) download()
            }catch(e:CancellationException){stage=Stage.IDLE;throw e}
            catch(_:Exception){if(expected!=null){dropFile();release=null;visible=false}else if(file==null)release=null;stage=Stage.UNAVAILABLE;if(!manual)visible=false}
        }
    }
    fun download(){
        val p=release?:return
        if(busy||file!=null)return
        bytes.value=Transfer(0,p.release.size);stage=Stage.DOWNLOADING
        job=scope.launch{
            try{
                val downloaded=withContext(Dispatchers.IO){engine.download(p){n,total->bytes.value=Transfer(n,total)}}
                file=downloaded;stage=Stage.READY
            }catch(e:CancellationException){stage=Stage.CANCELLED;throw e}
            catch(_:Exception){stage=Stage.ERROR}
        }
    }
    fun cancel(){if(stage==Stage.DOWNLOADING)job?.cancel()}
    fun openPermission(){
        if(file==null||busy)return
        runCatching{activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+activity.packageName)))}
            .onFailure{stage=Stage.ERROR}
    }
    fun install(){
        val p=release?:return
        val apk=file?:return
        if(busy)return
        if(!activity.packageManager.canRequestPackageInstalls()){stage=Stage.PERMISSION;return}
        stage=Stage.VERIFYING_INSTALL
        job=scope.launch{
            try{
                withContext(Dispatchers.IO){engine.verifyForInstall(p,apk)}
                if(!activity.packageManager.canRequestPackageInstalls()){stage=Stage.PERMISSION;return@launch}
                val uri=FileProvider.getUriForFile(activity,activity.packageName+".updates",apk)
                ensureActive()
                activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").apply{
                    clipData=ClipData.newRawUri(apk.name,uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
                stage=Stage.INSTALLER
            }catch(e:CancellationException){stage=Stage.READY;throw e}
            catch(_:Exception){dropFile();stage=Stage.ERROR}
        }
    }
}
