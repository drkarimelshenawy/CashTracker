package com.cashtracker.app

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject
import java.net.URL
import java.net.HttpURLConnection
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** Read-only public v2 release client. No credentials, device identifiers or business data transmitted. */
class UpdateClient(private val context:Context){
    companion object { private val downloadLock=Mutex() }
    val channel=AppCoreContract.CHANNEL
    private val endpoint="https://firestore.googleapis.com/v1/projects/appcore-2026/databases/(default)/documents/simpleReleases/cashtracker_android_"+channel
    data class Published(val release:AppCoreContract.Release,val revision:Long,val version:String,val notes:String)
    private fun connection(url:URL)= (url.openConnection() as HttpURLConnection).apply{
        instanceFollowRedirects=false;connectTimeout=12000;readTimeout=20000;useCaches=false
        setRequestProperty("Cache-Control","no-cache")
    }
    fun check():Published?=checkPolicy(false)
    internal fun checkForNotice():Published?=checkPolicy(true)
    private fun checkPolicy(notice:Boolean):Published?{
        
        val c=connection(URL(endpoint)).apply{if(notice){connectTimeout=3000;readTimeout=5000}}
        try{
            val code=c.responseCode
            if(code==404)return null
            if(code!=200)throw IOException("AppCore release lookup unavailable (HTTP "+code+")")
            val body=c.inputStream.use{input->
                val out=java.io.ByteArrayOutputStream();val b=ByteArray(4096)
                while(true){val n=input.read(b);if(n<0)break;check(out.size()+n<=128*1024){"Policy response too large"};out.write(b,0,n)}
                out.toString("UTF-8")
            }
            val f=JSONObject(body).getJSONObject("fields")
            fun str(k:String)=f.getJSONObject(k).getString("stringValue")
            fun int(k:String)=f.getJSONObject(k).getString("integerValue").toLong()
            fun bool(k:String)=f.getJSONObject(k).getBoolean("booleanValue")
            val r=AppCoreContract.Release(int("schemaVersion").toInt(),str("projectId"),str("platform"),str("channel"),str("state"),int("versionCode"),bool("stopped"),int("availableAt"),str("url"),int("size"),str("sha256"),str("signerSha256"))
            val revision=int("revision");val version=str("versionName")
            require(revision>0&&version.isNotBlank()&&version.length<=50&&r.versionCode in 1..2100000000L&&r.size in 1..104857600L)
            require(r.schemaVersion==2&&r.projectId==AppCoreContract.PROJECT&&r.platform==AppCoreContract.PLATFORM&&r.channel==channel&&r.state=="published")
            require(str("mode")=="optional"&&int("minimumVersion")==0L&&r.availableAt==0L&&int("mandatoryAt")==0L){"Unsupported update policy"}
            require(r.signerSha256.matches(Regex("[A-Fa-f0-9]{64}"))){"Invalid signing identity"}
            if(r.versionCode > installedCode() && !r.stopped) require(r.signerSha256.equals(signer(context.packageManager.getPackageInfo(context.packageName,flags)),true)){"Published update does not match installed signer"}
            return Published(r,revision,version,str("notes").take(2000))
        }finally{c.disconnect()}
    }
    @Suppress("DEPRECATION")
    private fun signer(info:PackageInfo):String{
        val signers=if(Build.VERSION.SDK_INT>=28)info.signingInfo?.apkContentsSigners else info.signatures
        require(signers?.size==1){"Unsupported signing identity"}
        return hash(signers!![0].toByteArray())
    }
    private fun hash(b:ByteArray)=MessageDigest.getInstance("SHA-256").digest(b).joinToString(""){"%02x".format(it.toInt() and 255)}
    @Suppress("DEPRECATION")
    private val flags get()=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    @Suppress("DEPRECATION")
    fun installedCode():Long=context.packageManager.getPackageInfo(context.packageName,0).let{if(Build.VERSION.SDK_INT>=28)it.longVersionCode else it.versionCode.toLong()}
    @Suppress("DEPRECATION")
    private fun validatePackage(file:File,r:AppCoreContract.Release){
        val pm=context.packageManager
        val info=pm.getPackageArchiveInfo(file.absolutePath,flags)?:throw IOException("Invalid APK archive")
        val code=if(Build.VERSION.SDK_INT>=28)info.longVersionCode else info.versionCode.toLong()
        require(info.packageName==context.packageName&&info.packageName==AppCoreContract.PACKAGE_ID&&code==r.versionCode){"APK identity or version mismatch"}
        val current=signer(pm.getPackageInfo(context.packageName,flags))
        require(current.equals(r.signerSha256,true)&&signer(info).equals(current,true)){"Signing certificate mismatch"}
    }
    /** Recheck live policy, exact cached bytes and signing identity just before the system installer. */
    suspend fun verifyForInstall(p:Published,file:File)=downloadLock.withLock{
        val current=check()?:throw IOException("Release not published")
        val r=current.release
        require(current==p&&AppCoreContract.eligible(r,installedCode(),System.currentTimeMillis(),channel)){"Policy changed or update is unavailable"}
        val parent=File(context.cacheDir,"updates").canonicalFile
        require(file.canonicalFile.parentFile?.parentFile==parent&&file.name=="CashTracker.apk"&&file.isFile&&file.length()==r.size)
        val md=MessageDigest.getInstance("SHA-256")
        file.inputStream().use{input->val b=ByteArray(65536);while(true){currentCoroutineContext().ensureActive();val n=input.read(b);if(n<0)break;md.update(b,0,n)}}
        require(md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}.equals(r.sha256,true)){"APK digest mismatch"}
        validatePackage(file,r)
        require(check()==p){"Release changed before installation"}
    }
    suspend fun download(p:Published,progress:(Long,Long)->Unit):File=downloadLock.withLock{
        val current=check()?:throw IOException("Release not published")
        val r=current.release
        require(current==p&&AppCoreContract.eligible(r,installedCode(),System.currentTimeMillis(),channel)){"Policy changed or update is unavailable"}
        require(signer(context.packageManager.getPackageInfo(context.packageName,flags)).equals(r.signerSha256,true)){"Update certificate differs from installed application"}
        val dir=File(context.cacheDir,"updates");check(dir.isDirectory||dir.mkdirs())
        // PackageManager needs a real .apk archive; each attempt has an independent staging path.
        val attempt=File(dir,UUID.randomUUID().toString());check(attempt.mkdir())
        val tmp=File(attempt,"staged.apk");val apk=File(attempt,"CashTracker.apk")
        var c:HttpURLConnection?=null
        var completed=false
        try{
            var url=URL(r.url);var redirected=0
            while(true){
                require(url.protocol=="https"&&url.userInfo==null&&url.port in listOf(-1,443)&&url.host in setOf("github.com","release-assets.githubusercontent.com","objects.githubusercontent.com")){"Unsafe download destination"}
                c=connection(url)
                val status=c.responseCode
                if(status in 300..399){
                    val next=c.getHeaderField("Location")?:throw IOException("Missing redirect")
                    c.disconnect();c=null;require(++redirected<=5);url=URL(url,next)
                }else {require(status==200){"Download HTTP "+status};break}
            }
            val md=MessageDigest.getInstance("SHA-256");var size=0L;var lastReport=0L
            progress(0,r.size)
            c!!.inputStream.use{i->tmp.outputStream().use{o->val b=ByteArray(65536)
                while(true){currentCoroutineContext().ensureActive();val n=i.read(b);if(n<0)break;size+=n;require(size<=r.size){"APK exceeds published size"};md.update(b,0,n);o.write(b,0,n);val now=android.os.SystemClock.elapsedRealtime();if(size==r.size||now-lastReport>=100){progress(size,r.size);lastReport=now}}
                o.fd.sync()
            }}
            require(size==r.size&&md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}.equals(r.sha256,true)){"APK digest or size mismatch"}
            validatePackage(tmp,r)
            require(check()==p){"Release changed during download"}
            currentCoroutineContext().ensureActive()
            check(tmp.renameTo(apk));completed=true;apk
        }finally{c?.disconnect();tmp.delete();if(!completed)attempt.deleteRecursively()}
    }
}
