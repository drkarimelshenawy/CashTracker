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
    private const val QUEUE="pending_popup_ids"
    private fun pendingIds(c:Context):List<String>{
        val p=prefs(c)
        val stored=runCatching{val a=JSONArray(p.getString(QUEUE,"[]"));List(a.length()){a.getString(it)}}.getOrDefault(emptyList())
        return (listOfNotNull(p.getString("pending_update_popup",null),p.getString("pending_popup",null))+stored).distinct().takeLast(100)
    }
    private fun queueEdit(c:Context,ids:List<String>,edit:android.content.SharedPreferences.Editor=prefs(c).edit())=edit.putString(QUEUE,JSONArray(ids).toString()).remove("pending_popup").remove("pending_update_popup")
    @Synchronized fun add(c:Context,id:String,title:String,body:String,update:Boolean,popup:Boolean=!update){
        val old=read(c)
        if(old.any{it.id==id})return
        val next=(listOf(Entry(id,title,body,update,System.currentTimeMillis()))+old).take(100)
        val a=JSONArray()
        next.forEach{a.put(JSONObject().put("id",it.id).put("title",it.title).put("body",it.body).put("update",it.update).put("time",it.time))}
        val edit=prefs(c).edit().putString("items",a.toString())
        // Keep each unread popup until an explicit acknowledgement. Never replace an earlier ordinary message.
        val ids=(pendingIds(c)+if(popup)listOf(id) else emptyList()).distinct().filter{candidate->next.any{it.id==candidate}}
        if(queueEdit(c,ids,edit).commit())changes.value++
    }
    private fun eligible(c:Context,entry:Entry,now:Long):Boolean{
        if(entry.time>now||now-entry.time>=24L*60*60*1000)return false
        if(!entry.update)return true
        val code=entry.id.removePrefix("update_").toLongOrNull()?:return false
        return UpdateNoticeContract.newer(code,BuildConfig.VERSION_CODE.toLong())
    }
    @Synchronized fun peekPendingPopup(c:Context):Entry?{
        val now=System.currentTimeMillis()
        val entries=read(c).associateBy{it.id}
        val ids=pendingIds(c);val valid=ids.filter{id->entries[id]?.let{eligible(c,it,now)}==true}
        if(valid!=ids&&queueEdit(c,valid).commit())changes.value++
        // Preserve ordinary FIFO and prioritize verified updates only when no dialog is open.
        return valid.mapNotNull(entries::get).firstOrNull{it.update}?:valid.firstOrNull()?.let(entries::get)
    }
    @Synchronized fun isPending(c:Context,id:String)=id in pendingIds(c)&&read(c).any{it.id==id&&eligible(c,it,System.currentTimeMillis())}
    @Synchronized fun acknowledgePopup(c:Context,id:String){
        val ids=pendingIds(c)
        if(id in ids&&queueEdit(c,ids.filterNot{it==id}).commit())changes.value++
    }
    @Synchronized fun dismissPendingUpdate(c:Context,code:Long){acknowledgePopup(c,"update_"+code)}
    @Synchronized fun clearPendingPopup(c:Context){
        if(pendingIds(c).isNotEmpty()&&queueEdit(c,emptyList()).commit())changes.value++
    }
    @Synchronized fun clear(c:Context){if(queueEdit(c,emptyList(),prefs(c).edit().remove("items")).commit())changes.value++}

}
@Composable internal fun CashInboxScreen(session:CashUpdateSession){
    val c=LocalContext.current
    val revision by CashNoticeInbox.revision.collectAsState()
    val entries=remember(revision){CashNoticeInbox.read(c)}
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
