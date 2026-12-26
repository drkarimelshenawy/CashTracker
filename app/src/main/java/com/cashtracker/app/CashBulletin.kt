package com.cashtracker.app

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Public, exact document read only; no account, installation or financial data included. */
internal class CashBulletinClient(context:Context){
    data class Display(val bulletin:CashBulletin,val cached:Boolean)
    private val prefs=context.applicationContext.getSharedPreferences("ct_public_bulletin",Context.MODE_PRIVATE)
    fun dismissed()=prefs.getLong("dismissed",0)
    fun dismiss(revision:Long){prefs.edit().putLong("dismissed",maxOf(revision,dismissed())).apply()}
    private fun stored()=runCatching{CashBulletinContract.parse(prefs.getString("payload","").orEmpty())}.getOrNull()
    fun cached(now:Long=System.currentTimeMillis()):Display?{
        if(!AppCoreInstallation.configured())return null
        val value=stored()
        return value?.takeIf{CashBulletinContract.visible(it,dismissed(),prefs.getLong("receivedAt",0),now)}?.let{Display(it,true)}
    }
    fun fetch():Display?{
        if(!AppCoreInstallation.configured())return null
        val connection=try{
            URL("https://firestore.googleapis.com/v1/projects/appcore-2026/databases/(default)/documents/"+CashBulletinContract.PATH)
                .openConnection() as HttpsURLConnection
        }catch(_:java.io.IOException){return cached()}
        try{
            connection.instanceFollowRedirects=false
            connection.connectTimeout=6000;connection.readTimeout=6000;connection.useCaches=false
            when(val status=connection.responseCode){
                200->Unit
                408,429,in 500..599->return cached()
                else->{
                    // Missing/revoked access is not a valid active bulletin. Preserve revision protection.
                    prefs.edit().remove("receivedAt").apply()
                    return null
                }
            }
            val raw=connection.inputStream.use{input->
                val out=java.io.ByteArrayOutputStream();val buf=ByteArray(4096)
                while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=16384);out.write(buf,0,n)}
                out.toString("UTF-8")
            }
            val value=CashBulletinContract.parse(raw)
            require(CashBulletinContract.accepts(value,stored()))
            val now=System.currentTimeMillis()
            check(prefs.edit().putString("payload",raw).putLong("receivedAt",now).commit())
            return value.takeIf{CashBulletinContract.visible(it,dismissed(),now,now)}?.let{Display(it,false)}
        }catch(_:java.io.IOException){return cached()}
        catch(_:Exception){prefs.edit().remove("receivedAt").apply();return null}
        finally{connection.disconnect()}
    }
}

@Composable internal fun CashBulletinBanner(foreground:Boolean){
    val context=LocalContext.current
    val client=remember(context){CashBulletinClient(context)}
    var current by remember(client){mutableStateOf<CashBulletinClient.Display?>(null)}
    LaunchedEffect(client,foreground){
        if(!foreground)return@LaunchedEffect
        current=withContext(Dispatchers.IO){client.cached()}
        while(true){
            current=try{withContext(Dispatchers.IO){client.fetch()}}
            catch(e:CancellationException){throw e}
            catch(_:Exception){null}
            delay(2*60*1000L)
        }
    }
    current?.let{display->
        CashBulletinCard(display.bulletin,display.cached){
            client.dismiss(display.bulletin.revision)
            current=null
        }
    }
}

/** Fixed single-line announcement directly below the home header. Always loop the line, including a short message. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable internal fun CashBulletinCard(bulletin:CashBulletin,cached:Boolean,onDismiss:()->Unit){
    var details by remember(bulletin.revision){mutableStateOf(false)}
    val line=remember(bulletin,cached){
        (bulletin.title+" · "+bulletin.body+if(cached)" · آخر نسخة محفوظة" else "")
            .replace(Regex("\\s+")," ").trim()
    }
    Surface(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.primaryContainer){
        Row(Modifier.fillMaxWidth().heightIn(min=44.dp).padding(start=12.dp,end=4.dp),
            horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
            Icon(painterResource(R.drawable.ct_notification),contentDescription="إعلان",
                modifier=Modifier.size(19.dp),tint=MaterialTheme.colorScheme.onPrimaryContainer)
            BoxWithConstraints(Modifier.weight(1f).clickable(onClickLabel="عرض تفاصيل الإعلان"){details=true}){
                // The viewport-sized spacer makes even a one-word announcement overflow
                // the marquee's measured child. The dismiss control remains outside it.
                val viewport=maxWidth
                Row(Modifier.fillMaxWidth().basicMarquee(iterations=Int.MAX_VALUE,repeatDelayMillis=0,
                    initialDelayMillis=0,spacing=androidx.compose.foundation.MarqueeSpacing(0.dp),velocity=32.dp),
                    verticalAlignment=Alignment.CenterVertically){
                    Text(line,style=MaterialTheme.typography.bodySmall,maxLines=1,softWrap=false,
                        overflow=TextOverflow.Clip,color=MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.width(viewport))
                }
            }
            IconButton(onClick=onDismiss,modifier=Modifier.semantics{contentDescription="إغلاق الإعلان"}){
                Text("×",style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
    if(details)AlertDialog(onDismissRequest={details=false},
        title={Text(bulletin.title)},
        text={Column(Modifier.heightIn(max=380.dp).verticalScroll(rememberScrollState())){
            Text(bulletin.body,style=MaterialTheme.typography.bodyMedium)
        }},
        confirmButton={TextButton(onClick={details=false}){Text("تم")}},
        dismissButton={TextButton(onClick={details=false;onDismiss()}){Text("إخفاء الإعلان")}})
}
