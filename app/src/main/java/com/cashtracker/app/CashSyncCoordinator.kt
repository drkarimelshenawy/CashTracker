package com.cashtracker.app

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** HatchTracker's conservative revision/baseline protocol, adapted to CashTracker saved collections. */
internal object CashSyncCoordinator {
    private val lock=Any()
    private val revisions=MutableStateFlow(0L)
    val changed=revisions.asStateFlow()
    internal enum class Action { NONE, PUSH, PULL, CONFLICT }
    internal fun decide(local:String,base:String?,remote:String?,empty:Boolean):Action=when{
        remote==null->if(base==null)Action.PUSH else Action.CONFLICT
        local==remote->Action.NONE
        base==null->if(empty)Action.PULL else Action.CONFLICT
        remote==base->Action.PUSH
        local==base->Action.PULL
        else->Action.CONFLICT
    }
    fun sync(context:Context, suppliedToken:String?=null)=synchronized(lock){
        val c=CashVault.open(context)
        CashVault.checkActive(c)
        val a=GoogleAccountSession.current(c)?:throw DriveConsentRequired()
        check(CashSyncPrefs.linked(c));CashSyncPrefs.state(c,a.uid,"syncing")
        val temp=File.createTempFile("ctsync-",".stage",c.cacheDir);check(temp.delete()&&temp.mkdir())
        try{
            val drive=DriveSyncStore(c,a,suppliedToken?:DriveAuthorization.token(c,a));drive.verifyAccount()
            val localFile=File(temp,"local.zip");val local=CashSyncArchive.snapshot(c,localFile)
            var confirmedPdfSnapshot=localFile
            val history=drive.revisions()
            val parentIds=history.map{it.parent}.filter{it.isNotBlank()}.toSet()
            val heads=history.filter{it.revision !in parentIds}
            if(history.isNotEmpty()&&heads.size!=1)throw CashStorageConflict()
            val head=heads.singleOrNull();val base=CashSyncPrefs.baseline(c,a.uid)
            if(base!=null&&history.none{it.revision==base.revision&&it.hash==base.hash}&&local!=base.hash&&local!=head?.hash)throw CashStorageConflict()
            val action=decide(local,base?.hash,head?.hash,CashSyncArchive.files(c.filesDir).isEmpty())
            val password=CashSyncPrefs.password(c,a.uid)
            // Verify the remote snapshot, even if metadata agrees, before trusting a new baseline.
            if(head!=null&&(base?.revision!=head.revision||action==Action.PULL)){
                val wire=File(temp,"remote.bin");drive.download(head,wire);val zip=File(temp,"remote.zip")
                if(head.encrypted){val key=password?:throw IllegalStateException("SYNC_PASSWORD_REQUIRED");wire.inputStream().use{i->zip.outputStream().use{o->BackupCrypto.decrypt(i,o,key)}}}
                else check(wire.renameTo(zip))
                val stage=File(temp,"remote").apply{mkdirs()};CashSyncArchive.unpack(zip,stage,c);require(CashSyncArchive.hash(stage)==head.hash)
                if(action==Action.PULL){
                    check(CashSyncPrefs.linked(c)&&GoogleAccountSession.current(c)?.uid==a.uid)
                    CashSyncArchive.apply(c,stage,local,head.hash);revisions.value++
                    confirmedPdfSnapshot=zip
                }
            }
            var confirmedHead=head
            when(action){
                Action.CONFLICT->throw CashStorageConflict()
                Action.PUSH->{
                    val parent=head?.revision.orEmpty()
                    if(head?.encrypted==true&&password==null)throw IllegalStateException("SYNC_PASSWORD_REQUIRED")
                    // Recheck head before publishing; concurrent uploads retain both revision branches.
                    if(drive.revisions().map{it.revision}.toSet()!=history.map{it.revision}.toSet())throw CashStorageConflict()
                    val revision=DriveRecovery.revision(CashSyncPrefs.device(c),local,listOfNotNull(head?.revision))
                    val wire=if(password==null)localFile else File(temp,"encrypted.ctbackup").also{localFile.inputStream().use{i->it.outputStream().use{o->BackupCrypto.encrypt(i,o,password)}}}
                    val deleted=java.util.zip.ZipFile(localFile).use{zip->zip.getEntry(PermanentDeletion.FILE)?.let{entry->
                        java.security.MessageDigest.getInstance("SHA-256").digest(zip.getInputStream(entry).use{it.readBytes()}).joinToString(""){"%02x".format(it.toInt() and 255)}
                    }}.orEmpty()
                    check(synchronized(CashDataLock.lock){CashSyncArchive.hash(c.filesDir)==local})
                    val published=drive.publish(wire,revision,parent,local,password!=null,deleted)
                    confirmedHead=published
                    CashSyncPrefs.synced(c,a.uid,published.revision,local)
                }
                else->{val r=requireNotNull(head);CashSyncPrefs.synced(c,a.uid,r.revision,r.hash)}
            }
            val verified=requireNotNull(confirmedHead)
            // Do not purge historical files until the new, sanitized snapshot has been uploaded and verified.
            if(verified.deletionHash.isNotBlank()&&synchronized(CashDataLock.lock){CashSyncArchive.hash(c.filesDir)==verified.hash}){
                drive.purgeOlderDeletionRevisions(verified)
                val pdfDrive=DriveBackupStore(DriveAuthorization.token(c,a),checkActive={check(CashSyncPrefs.linked(c)&&GoogleAccountSession.current(c)?.uid==a.uid)})
                pdfDrive.verifyAccount(a.email)
                pdfDrive.purgeDeletedReports(confirmedPdfSnapshot){
                    val now=drive.revisions();val parents=now.map{it.parent}.toSet()
                    now.filter{it.revision !in parents}.singleOrNull()?.revision==verified.revision
                        && synchronized(CashDataLock.lock){CashSyncArchive.hash(c.filesDir)==verified.hash}
                }
            }
            // PDF export is a derived, separately consented operation. It is
            // never attempted for unresolved conflicts or an unverified snapshot.
            if(CashSyncPrefs.pdfEnabled(c))runCatching{
                val confirmed=checkNotNull(CashSyncPrefs.baseline(c,a.uid))
                CashPdfArchiveSync.run(c,a,confirmedPdfSnapshot){
                    val current=drive.revisions()
                    val parents=current.map{it.parent}.filter{it.isNotBlank()}.toSet()
                    val heads=current.filter{it.revision !in parents}
                    heads.size==1&&heads[0].revision==confirmed.revision&&heads[0].hash==confirmed.hash&&synchronized(CashDataLock.lock){CashSyncArchive.hash(c.filesDir)==confirmed.hash}
                }
            }.onFailure{if(CashSyncPrefs.pdfEnabled(c))CashSyncPrefs.pdfState(c,a.uid,"pending")}
        }catch(e:Exception){
            if(CashSyncPrefs.pdfEnabled(c))CashSyncPrefs.pdfState(c,a.uid,"waiting_data")
            CashSyncPrefs.state(c,a.uid,when(e){is CashStorageConflict->"conflict";is DriveConsentRequired->"permission";is DriveAccountMismatch->"account";else->if(e.message=="SYNC_PASSWORD_REQUIRED")"password" else "pending"})
            throw e
        }finally{temp.deleteRecursively()}
    }
}
class CashSyncWorker(c:Context,p:WorkerParameters):Worker(c,p){
    override fun doWork():Result{
        val scope=CashVault.openOrNull(applicationContext)?:return Result.success()
        if(!CashLicenseRuntime.active(applicationContext)||scope.ownerKey!=inputData.getString(CashSyncPrefs.WORK_OWNER)||!CashSyncPrefs.automatic(scope))return Result.success()
        return try{CashSyncCoordinator.sync(scope);Result.success()}
        catch(e:Exception){if(StorageReliability.retryable(e))Result.retry() else Result.success()}
    }
}
class CashLocalBackupWorker(c:Context,p:WorkerParameters):Worker(c,p){
    override fun doWork():Result=try{
        val scope=CashVault.openOrNull(applicationContext)
        if(scope!=null&&CashLicenseRuntime.active(applicationContext)&&scope.ownerKey==inputData.getString(CashSyncPrefs.WORK_OWNER)&&CashSyncPrefs.localAuto(scope))CashLocalBackups.create(scope)
        Result.success()
    }catch(_:Exception){Result.retry()}
}
internal object CashLocalBackups{
    fun list(c:Context)=File(c.filesDir,"ct-auto-backups").listFiles().orEmpty().filter{it.name.endsWith(".zip")}.sortedByDescending{it.lastModified()}
    fun create(c:Context):File=synchronized(CashDataLock.lock){
        val d=File(c.filesDir,"ct-auto-backups").apply{mkdirs()}
        val dest=File(d,"CashTracker-"+System.currentTimeMillis()+".zip")
        val tmp=File.createTempFile("ct-auto-",".tmp",d)
        try{tmp.outputStream().use{BackupExport.write(c,it)};check(tmp.renameTo(dest));list(c).drop(7).forEach{it.delete()};dest}finally{tmp.delete()}
    }
}
