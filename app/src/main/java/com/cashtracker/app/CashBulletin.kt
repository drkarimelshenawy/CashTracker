package com.cashtracker.app

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
        val bulletin=display.bulletin
        OutlinedCard(Modifier.fillMaxWidth()){
            Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text("إعلان من CashTracker"+if(display.cached)" · آخر نسخة محفوظة" else "",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                Text(bulletin.title,style=MaterialTheme.typography.titleMedium)
                var expanded by remember(bulletin.revision){mutableStateOf(false)}
                Text(bulletin.body,maxLines=if(expanded)Int.MAX_VALUE else 4,overflow=TextOverflow.Ellipsis)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                    if(bulletin.body.length>120)TextButton(onClick={expanded=!expanded}){Text(if(expanded)"عرض أقل" else "المزيد")}
                    TextButton(onClick={client.dismiss(bulletin.revision);current=null}){Text("إغلاق")}
                }
            }
        }
    }
}
