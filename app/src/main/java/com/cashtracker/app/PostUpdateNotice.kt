package com.cashtracker.app

import android.content.Context
import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal data class PostUpdateNotice(val versionCode:Long,val versionName:String,val enabled:Boolean,val body:String,val developerIntro:Boolean)
internal object PostUpdatePolicy {
    const val MAX_BUILD=2100000000L
    /** An existing install is an upgrade even when its older APK did not know about this feature. */
    fun pending(previous:Long,installed:Long,firstInstall:Long,lastUpdate:Long,existingPending:Long):Long {
        if(installed !in 1..MAX_BUILD)return 0
        if(firstInstall>0&&lastUpdate<=firstInstall)return 0
        if(previous==installed)return existingPending.takeIf{it==installed}?:0
        if(previous>installed)return 0
        return if(previous in 1 until installed || (previous==0L&&firstInstall>0&&lastUpdate>firstInstall))installed else 0
    }
    fun parse(fields:JSONObject,expected:Long):PostUpdateNotice {
        fun num(k:String)=fields.getJSONObject(k).getString("integerValue").toLong()
        fun str(k:String)=fields.getJSONObject(k).getString("stringValue")
        fun bool(k:String)=fields.getJSONObject(k).getBoolean("booleanValue")
        require(expected in 1..MAX_BUILD&&num("schemaVersion")==1L&&str("projectId")=="cashtracker"&&str("platform")=="android"&&str("channel")=="production"&&num("versionCode")==expected)
        val name=str("versionName");val enabled=bool("enabled");val body=str("body");val intro=bool("developerIntro")
        require(name.isNotBlank()&&name.length<=50&&body.length<=2000&&if(enabled)body.isNotBlank()else body.isEmpty()&&!intro)
        return PostUpdateNotice(expected,name,enabled,body,intro)
    }
}

internal interface PostUpdateSource {
    fun observeInstall():Long
    fun pending():Long
    fun acknowledge(code:Long):Boolean
    fun claimIntro(code:Long):Boolean = true
    fun cached(code:Long):PostUpdateNotice?
    fun fetch(code:Long):PostUpdateNotice?
}
internal class PostUpdateStore(context:Context):PostUpdateSource {
    private val app=context.applicationContext
    private val prefs=app.getSharedPreferences("ct_post_update_v1",Context.MODE_PRIVATE)
    @Synchronized override fun observeInstall():Long {
        val info=app.packageManager.getPackageInfo(app.packageName,0)
        val installed=UpdateClient(app).installedCode()
        val pending=PostUpdatePolicy.pending(prefs.getLong("lastVersion",0),installed,info.firstInstallTime,info.lastUpdateTime,prefs.getLong("pending",0))
        val edit=prefs.edit().putLong("lastVersion",installed).putLong("pending",pending)
        prefs.all.keys.filter{it.startsWith("record_")&&it.removePrefix("record_").toLongOrNull()?.let{n->n<installed}==true}.forEach{edit.remove(it)}
        check(edit.commit())
        return pending
    }
    override fun pending()=prefs.getLong("pending",0)
    @Synchronized override fun claimIntro(code:Long):Boolean =
        pending()==code && prefs.getLong("introShown",0)!=code &&
            prefs.edit().putLong("introShown",code).commit()
    @Synchronized override fun acknowledge(code:Long):Boolean = pending()==code&&prefs.edit().putLong("pending",0).remove("record_"+code).commit()
    override fun cached(code:Long):PostUpdateNotice?=runCatching {
        val raw=prefs.getString("record_"+code,null)?:return null
        PostUpdatePolicy.parse(JSONObject(raw).getJSONObject("fields"),code)
    }.getOrNull()
    /** Fetch only the exact build's public document. No FCM, tokens or business data. */
    override fun fetch(code:Long):PostUpdateNotice? {
        require(code in 1..PostUpdatePolicy.MAX_BUILD)
        val c=URL("https://firestore.googleapis.com/v1/projects/appcore-2026/databases/(default)/documents/cashtrackerPostUpdateNotices/"+code).openConnection() as HttpsURLConnection
        try{
            c.instanceFollowRedirects=false;c.connectTimeout=3000;c.readTimeout=5000;c.useCaches=false
            if(c.responseCode!=200)return null
            val raw=c.inputStream.use{input->
                val out=java.io.ByteArrayOutputStream();val b=ByteArray(4096)
                while(true){val n=input.read(b);if(n<0)break;require(out.size()+n<=24576);out.write(b,0,n)}
                out.toString("UTF-8")
            }
            val record=PostUpdatePolicy.parse(JSONObject(raw).getJSONObject("fields"),code)
            // A racing background prefetch must never change the installed-build acknowledgement.
            check(prefs.edit().putString("record_"+code,raw).commit())
            return record
        }finally{c.disconnect()}
    }
}

@Composable internal fun CashPostUpdatePopup(eligible:Boolean,onVisibility:(Boolean)->Unit,source:PostUpdateSource?=null){
    val context=LocalContext.current
    val store=remember(context,source){source?:PostUpdateStore(context)}
    var notice by remember{mutableStateOf<PostUpdateNotice?>(null)}
    LaunchedEffect(store,eligible){
        if(!eligible){notice=null;return@LaunchedEffect}
        val build=runCatching{store.observeInstall()}.getOrDefault(0L)
        if(build<=0)return@LaunchedEffect
        // On upgrades via the in-app installer the exact data may already be cached.
        // A direct APK update waits silently for the first successful read, never blocking Home.
        while(store.pending()==build){
            val n=withContext(Dispatchers.IO){store.cached(build)?:runCatching{store.fetch(build)}.getOrNull()}
            if(n!=null){
                if(n.enabled)notice=n else store.acknowledge(build)
                break
            }
            delay(60_000L)
        }
    }
    val shown=eligible&&notice!=null
    LaunchedEffect(shown){onVisibility(shown)}
    notice?.takeIf{shown}?.let{n->
        var intro by androidx.compose.runtime.saveable.rememberSaveable(n.versionCode){mutableStateOf(n.developerIntro&&ValueAnimator.areAnimatorsEnabled())}
        Dialog(onDismissRequest={},properties=DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false)){
            Surface(shape=RoundedCornerShape(22.dp),color=if(intro)Color(0xFF0A1723) else MaterialTheme.colorScheme.surface,modifier=Modifier.fillMaxWidth().widthIn(max=420.dp)){
                if(intro){
                    LaunchedEffect(n.versionCode){if(store.claimIntro(n.versionCode))delay(2150L);intro=false}
                    Column(Modifier.fillMaxWidth().heightIn(min=260.dp).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                        KAIntroAnimation()
                        Text("Developed by K.A",style=MaterialTheme.typography.titleMedium,color=Color(0xFFE6C17A),textAlign=TextAlign.Center)
                    }
                }else Column(Modifier.padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Surface(shape=RoundedCornerShape(20.dp),color=MaterialTheme.colorScheme.primaryContainer){Box(Modifier.size(60.dp),contentAlignment=Alignment.Center){Text("✓",style=MaterialTheme.typography.headlineMedium,color=MaterialTheme.colorScheme.onPrimaryContainer)}}
                    Text("الجديد في هذا التحديث",style=MaterialTheme.typography.titleLarge,textAlign=TextAlign.Center)
                    Text("الإصدار "+n.versionName,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.fillMaxWidth().heightIn(max=280.dp).verticalScroll(rememberScrollState())){
                        Text(n.body,style=MaterialTheme.typography.bodyMedium)
                    }
                    Button(onClick={if(store.acknowledge(n.versionCode))notice=null},modifier=Modifier.fillMaxWidth()){Text("تم")}
                }
            }
        }
    }
}

/** Animate the real artwork, not a replacement circular stroke. */
@Composable private fun KAIntroAnimation(){
    val progress=remember{Animatable(0f)}
    LaunchedEffect(Unit){progress.animateTo(2.05f,tween(2050,easing=androidx.compose.animation.core.LinearEasing))}
    val t=progress.value
    fun phase(start:Float,length:Float):Float{
        val p=((t-start)/length).coerceIn(0f,1f)
        return p*p*(3-2*p)
    }
    Box(Modifier.size(184.dp),contentAlignment=Alignment.Center){
        Box(Modifier.size(150.dp)){
            val letterAlpha=phase(.08f,.50f)
            Image(painterResource(R.drawable.ka_intro_letters),"K.A",
                Modifier.matchParentSize().graphicsLayer{
                    alpha=letterAlpha;scaleX=.92f+.08f*letterAlpha;scaleY=scaleX
                })
            KARevealLayer(R.drawable.ka_intro_top,phase(.42f,.72f))
            KARevealLayer(R.drawable.ka_intro_bottom,phase(1.04f,.58f),reverse=true)
            KARevealLayer(R.drawable.ka_intro_sweep,phase(.62f,.72f),glint=phase(1.22f,.65f))
            Image(painterResource(R.drawable.ka_intro_dot),null,
                Modifier.matchParentSize().graphicsLayer{alpha=phase(1.32f,.22f)})
        }
    }
}

@Composable private fun BoxScope.KARevealLayer(asset:Int,progress:Float,reverse:Boolean=false,glint:Float=-1f){
    Image(painterResource(asset),null,Modifier.matchParentSize()
        .graphicsLayer{compositingStrategy=CompositingStrategy.Offscreen}
        .drawWithContent{
            val left=if(reverse)size.width*(1f-progress) else 0f
            val right=if(reverse)size.width else size.width*progress
            clipRect(left=left,right=right){
                this@drawWithContent.drawContent()
                if(glint>0f&&glint<1f){
                    val x=size.width*(1.24f*glint-.12f)
                    val span=size.width*.12f
                    drawRect(Brush.linearGradient(
                        listOf(Color.Transparent,Color(0xFFFFF1C2),Color.Transparent),
                        start=Offset(x-span,0f),end=Offset(x+span,0f)),
                        blendMode=BlendMode.SrcAtop)
                }
            }
        })
}
