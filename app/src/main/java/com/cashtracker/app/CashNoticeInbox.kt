package com.cashtracker.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object CashNoticeInbox {
    const val OPEN="com.cashtracker.app.OPEN_NOTICES"
    data class Entry(val id:String,val title:String,val body:String,val update:Boolean,val time:Long)
    private val changes=MutableStateFlow(0L)
    val revision=changes.asStateFlow()
    private fun prefs(c:Context)=c.getSharedPreferences("ct_notice_inbox",Context.MODE_PRIVATE)
    @Synchronized fun read(c:Context):List<Entry> = runCatching {
        val a=JSONArray(prefs(c).getString("items","[]"))
        List(a.length()){i->a.getJSONObject(i).let{Entry(it.getString("id"),it.getString("title"),it.getString("body"),it.getBoolean("update"),it.getLong("time"))}}
    }.getOrDefault(emptyList())
    @Synchronized fun add(c:Context,id:String,title:String,body:String,update:Boolean,popup:Boolean=!update){
        val old=read(c)
        if(old.any{it.id==id})return
        val next=(listOf(Entry(id,title,body,update,System.currentTimeMillis()))+old).take(100)
        val a=JSONArray()
        next.forEach{a.put(JSONObject().put("id",it.id).put("title",it.title).put("body",it.body).put("update",it.update).put("time",it.time))}
        val edit=prefs(c).edit().putString("items",a.toString())
        // Keep separate pending notices so a regular message cannot erase a
        // verified update popup (or vice versa). The inbox always retains both.
        if(popup)edit.putString(if(update)"pending_update_popup" else "pending_popup",id)
        if(edit.commit())changes.value++
    }
    @Synchronized fun takePendingPopup(c:Context):Entry?{
        val p=prefs(c)
        val now=System.currentTimeMillis()
        val entries=read(c)
        val ordinary=p.getString("pending_popup",null)
        val update=p.getString("pending_update_popup",null)
        // Prioritize an available verified update; a stale/historical item is never shown.
        for((key,id) in listOf("pending_update_popup" to update,"pending_popup" to ordinary)){
            if(id==null)continue
            if(!p.edit().remove(key).commit())return null
            val entry=entries.firstOrNull{it.id==id&&now>=it.time&&now-it.time<24L*60*60*1000} ?: continue
            if(entry.update){
                val code=entry.id.removePrefix("update_").toLongOrNull()?:continue
                if(!UpdateNoticeContract.newer(code,BuildConfig.VERSION_CODE.toLong()))continue
            }
            return entry
        }
        return null
    }
    @Synchronized fun dismissPendingUpdate(c:Context,code:Long){
        if(prefs(c).getString("pending_update_popup",null)=="update_"+code&&prefs(c).edit().remove("pending_update_popup").commit())changes.value++
    }
    @Synchronized fun clearPendingPopup(c:Context){
        val p=prefs(c)
        if((p.contains("pending_popup")||p.contains("pending_update_popup"))&&p.edit().remove("pending_popup").remove("pending_update_popup").commit())changes.value++
    }
    @Synchronized fun clear(c:Context){if(prefs(c).edit().remove("items").remove("pending_popup").remove("pending_update_popup").commit())changes.value++}

}
@Composable internal fun CashInboxScreen(session:CashUpdateSession){
    val c=LocalContext.current
    val revision by CashNoticeInbox.revision.collectAsState()
    val entries=remember(revision){CashNoticeInbox.read(c)}
    LaunchedEffect(revision){CashNoticeInbox.clearPendingPopup(c)}
    if(entries.isEmpty())Text("لا توجد إشعارات")
    else {
        var confirm by remember{mutableStateOf(false)}
        TextButton(onClick={confirm=true}){Text("مسح السجل")}
        if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("مسح سجل الإشعارات؟")},confirmButton={TextButton(onClick={CashNoticeInbox.clear(c);confirm=false}){Text("مسح")}},dismissButton={TextButton(onClick={confirm=false}){Text("إلغاء")}})
        entries.forEach{item->FormGroup(item.title){
            Text(item.body)
            Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(item.time)),style=MaterialTheme.typography.bodySmall)
            if(item.update)OutlinedButton(onClick={session.check(true)},modifier=Modifier.fillMaxWidth()){Text("التحقق من التحديث")}
        }}
    }
}
@Composable internal fun CashUpdatesScreen(session:CashUpdateSession){
    val c=LocalContext.current
    var check by remember{mutableStateOf(CashUpdatePreferences.autoCheck(c))}
    var download by remember{mutableStateOf(CashUpdatePreferences.autoDownload(c))}
    var wifi by remember{mutableStateOf(CashUpdatePreferences.wifiOnly(c))}
    FormGroup("الإصدار الحالي"){
        DetailLine("الإصدار",BuildConfig.VERSION_NAME)
        AppCoreUpdatePanel(true,session)
    }
    FormGroup("خيارات التحديث"){
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("التحقق التلقائي",Modifier.weight(1f));Switch(check,{check=it;CashUpdatePreferences.set(c,"check",it)})}
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("تنزيل تلقائي أثناء استخدام التطبيق",Modifier.weight(1f));Switch(download,{download=it;CashUpdatePreferences.set(c,"download",it)})}
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Text("التنزيل التلقائي عبر Wi-Fi فقط",Modifier.weight(1f));Switch(wifi,{wifi=it;CashUpdatePreferences.set(c,"wifi",it)},enabled=download)}
        Text("يحتاج تثبيت التحديث إلى موافقتك من نافذة Android.",style=MaterialTheme.typography.bodySmall)
    }
    AppCoreNotificationSettings(true)
}
