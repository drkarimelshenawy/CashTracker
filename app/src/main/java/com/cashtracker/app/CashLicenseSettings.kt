package com.cashtracker.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.cashtracker.app.licensing.LicenseStatusContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun licenseDate(millis:Long):String=
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd-MM-yyyy  HH:mm",Locale.US))

internal fun licenseRemaining(millis:Long):String{
    val minutes=millis.coerceAtLeast(0L)/60000L
    val days=minutes/1440L
    val hours=(minutes%1440L)/60L
    return when{
        millis<=0L->"انتهت الصلاحية"
        minutes<1L->"أقل من دقيقة"
        days>0L->"$days يوم و $hours ساعة"
        hours>0L->"$hours ساعة و ${minutes%60L} دقيقة"
        else->"$minutes دقيقة"
    }
}

/** Read-only settings screen: this panel cannot grant, extend or replace a license. */
@Composable internal fun CashLicenseSettingsPanel(activity:ComponentActivity){
    var info by remember{mutableStateOf<CashLicenseRuntime.SettingsInfo?>(null)}
    var loading by remember{mutableStateOf(true)}
    var message by remember{mutableStateOf("")}
    var refreshing by remember{mutableStateOf(false)}
    var supportFallback by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val colors=MaterialTheme.colorScheme
    LaunchedEffect(activity){
        while(true){
            info=withContext(Dispatchers.IO){CashLicenseRuntime.settingsInfo(activity)}
            loading=false
            delay(60000L)
        }
    }
    val current=info
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp),colors=CardDefaults.cardColors(containerColor=colors.surface),border=BorderStroke(1.dp,colors.outlineVariant)){
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                Text("حالة الترخيص",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                Surface(shape=RoundedCornerShape(8.dp),color=if(current!=null)colors.primaryContainer else colors.surfaceVariant){
                    Text(if(current!=null)"✓ نشط" else if(loading)"جاري التحقق" else "يلزم التحقق",Modifier.padding(horizontal=8.dp,vertical=4.dp),style=MaterialTheme.typography.labelMedium,color=if(current!=null)colors.onPrimaryContainer else colors.onSurfaceVariant)
                }
            }
            if(current!=null){
                val lease=current.lease
                Text("ترخيص موقّع وصالح لهذا الحساب والجهاز.",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                HorizontalDivider(color=colors.outlineVariant)
                Text("البريد الإلكتروني المرخّص",style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                Text(current.email,style=MaterialTheme.typography.bodyMedium.copy(textDirection=TextDirection.Ltr),modifier=Modifier.fillMaxWidth(),fontWeight=FontWeight.SemiBold)
                HorizontalDivider(color=colors.outlineVariant)
                LicenseSettingRow("نوع الترخيص",if(lease.automaticTrial)"تجربة مجانية تلقائية" else if(lease.tier=="trial")"تجريبي" else "كامل")
                // issuedAt is the last signed lease issuance, not the original activation date.
                LicenseSettingRow("آخر تفعيل / تجديد",licenseDate(lease.issuedAt))
                LicenseSettingRow("انتهاء صلاحية الترخيص",if(lease.permanent)"دائم" else licenseDate(lease.licenseExpiresAt))
                LicenseSettingRow("المدة المتبقية",if(lease.permanent)"بدون انتهاء" else licenseRemaining(lease.remainingMillis()),true)
                LicenseSettingRow("صالح دون اتصال حتى",licenseDate(lease.offlineUntil))
                Text("المدة دون اتصال مستقلة عن مدة الترخيص الكاملة.",style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                if(current.lastConfirmed==LicenseStatusContract.Outcome.ACTIVE)Text("آخر فحص مؤكد من AppCore: نشط",style=MaterialTheme.typography.labelSmall,color=colors.primary)
                else Text("الحالة الحالية مبنية على الترخيص المحلي الموقّع.",style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
            }else if(!loading)Text("لا تتوفر بيانات ترخيص مؤكدة للحساب الحالي.",style=MaterialTheme.typography.bodySmall,color=colors.error)
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            if(message.isNotBlank())Text(message,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
            Button(onClick={
                scope.launch{
                    refreshing=true;message=""
                    val outcome=withContext(Dispatchers.IO){
                        val result=runCatching{CashLicenseRuntime.pollStatus(activity)}.getOrDefault(LicenseStatusContract.Outcome.UNKNOWN)
                        if(result.confirmedDenial())runCatching{CashSyncPrefs.pauseForAccountSwitch(activity)}
                        result
                    }
                    info=withContext(Dispatchers.IO){CashLicenseRuntime.settingsInfo(activity)}
                    message=when{
                        outcome==LicenseStatusContract.Outcome.ACTIVE->"تم التأكد من حالة الترخيص."
                        outcome.confirmedDenial()->"تم تحديث حالة الترخيص. سيتم الانتقال إلى صفحة التفعيل."
                        else->"لم تتوفر نتيجة جديدة الآن. سيظل العمل وفق الصلاحية المحلية الحالية."
                    }
                    refreshing=false
                }
            },enabled=!refreshing&&!loading&&current!=null,modifier=Modifier.fillMaxWidth().heightIn(min=44.dp),shape=RoundedCornerShape(9.dp)){
                if(refreshing){CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp,color=colors.onPrimary);Spacer(Modifier.width(6.dp))}
                Text(if(refreshing)"جاري التحقق…" else "تحديث حالة الترخيص")
            }
            Text("التحديث يفحص الحالة فقط ولا يجدد الترخيص أو يمدد صلاحيته.",style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
        }
    }
    OutlinedButton(onClick={
        val uri=Uri.parse("mailto:"+CashLicensePresentation.SUPPORT_EMAIL+
            "?subject="+Uri.encode(CashLicensePresentation.SUPPORT_SUBJECT)+
            "&body="+Uri.encode(CashLicensePresentation.supportBody(current?.email,BuildConfig.VERSION_NAME)))
        try{activity.startActivity(Intent(Intent.ACTION_SENDTO,uri))}
        catch(_:ActivityNotFoundException){supportFallback=true}
        catch(_:SecurityException){supportFallback=true}
    },modifier=Modifier.fillMaxWidth().heightIn(min=44.dp),shape=RoundedCornerShape(9.dp)){Text("التواصل مع الدعم")}
    if(supportFallback)AlertDialog(onDismissRequest={supportFallback=false},title={Text("الدعم الفني")},text={Text(CashLicensePresentation.SUPPORT_EMAIL,style=MaterialTheme.typography.bodyMedium.copy(textDirection=TextDirection.Ltr))},
        confirmButton={TextButton(onClick={
            val clipboard=activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("CashTracker support",CashLicensePresentation.SUPPORT_EMAIL));supportFallback=false
        }){Text("نسخ البريد")}},dismissButton={TextButton(onClick={supportFallback=false}){Text("إغلاق")}})
}

@Composable private fun LicenseSettingRow(label:String,value:String,emphasize:Boolean=false){
    Row(Modifier.fillMaxWidth().padding(vertical=3.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall,fontWeight=if(emphasize)FontWeight.Bold else FontWeight.Medium,color=if(emphasize)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}
