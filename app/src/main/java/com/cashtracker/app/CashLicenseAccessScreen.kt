package com.cashtracker.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Until a valid signed license exists, no business screens or operations are mounted. */
@Composable internal fun CashLicenseAccessScreen(activity:ComponentActivity,onChanged:()->Unit){
    var code by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    val ready=CashLicenseRuntime.configured()
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),contentAlignment=Alignment.Center){
        Column(verticalArrangement=Arrangement.spacedBy(12.dp),modifier=Modifier.fillMaxWidth()){
            Text("ترخيص CashTracker",style=MaterialTheme.typography.headlineSmall)
            Text(when(CashLicenseRuntime.confirmedStatus(activity)){
                com.cashtracker.app.licensing.LicenseStatusContract.Outcome.REVOKED->"تم إلغاء الترخيص. بياناتك محفوظة."
                com.cashtracker.app.licensing.LicenseStatusContract.Outcome.SUSPENDED->"الترخيص موقوف مؤقتًا. بياناتك محفوظة."
                com.cashtracker.app.licensing.LicenseStatusContract.Outcome.UPDATE_REQUIRED->"يلزم تحديث التطبيق للمتابعة. بياناتك محفوظة."
                com.cashtracker.app.licensing.LicenseStatusContract.Outcome.EXPIRED,com.cashtracker.app.licensing.LicenseStatusContract.Outcome.RENEWAL_REQUIRED->"انتهت صلاحية الترخيص. بياناتك محفوظة."
                com.cashtracker.app.licensing.LicenseStatusContract.Outcome.ACCOUNT_CHANGED,com.cashtracker.app.licensing.LicenseStatusContract.Outcome.DEVICE_RETIRED->"الترخيص غير مرتبط بهذا الحساب أو الجهاز. بياناتك محفوظة."
                else->"يلزم ترخيص ساري لاستخدام وظائف التطبيق. بياناتك محفوظة."
            })
            if(!ready)Text("خدمة التراخيص لم تُجهّز لهذا الإصدار بعد.",color=MaterialTheme.colorScheme.error)
            OutlinedTextField(code,{code=it.take(64)},modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("كود التفعيل (إن وجد)")},enabled=!busy&&ready)
            Button(onClick={scope.launch{
                busy=true;message=""
                val result=withContext(Dispatchers.IO){runCatching{CashLicenseRuntime.authorize(activity,code)}}
                busy=false
                if(result.getOrDefault(false)){onChanged();CashSyncPrefs.schedule(activity)}else message="تعذر تأكيد الترخيص. راجع الكود أو الاتصال وحاول مرة أخرى."
            }},enabled=ready&&!busy,modifier=Modifier.fillMaxWidth()){Text(if(busy)"جاري التأكد…" else "تفعيل / تجديد الترخيص")}
            if(message.isNotBlank())Text(message,color=MaterialTheme.colorScheme.error)
            TextButton(onClick={scope.launch{runCatching{GoogleAccountSession.signOut(activity)};onChanged()}},enabled=!busy){Text("تسجيل الخروج")}
        }
    }
}
