package com.cashtracker.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cashtracker.app.licensing.LeaseGate

internal enum class CashLoginLicensePhase { IDLE, CHECKING, VERIFIED, ALLOWED, BLOCKED }

/** Presentation only. VERIFIED is emitted only by the caller after a valid signed lease exists. */
@Composable internal fun CashLicenseLoginCheckDialog(verified:Boolean,trialInfo:LeaseGate.DisplayInfo?=null){
    val trial=trialInfo?.takeIf{verified&&it.automaticTrial}
    val colors=MaterialTheme.colorScheme
    Dialog(onDismissRequest={},properties=DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false)){
        Surface(shape=RoundedCornerShape(24.dp),color=colors.surface){
            Column(Modifier.fillMaxWidth().padding(22.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                Image(painterResource(R.drawable.ct_mark),"CashTracker",Modifier.size(60.dp),contentScale=ContentScale.Fit)
                Surface(shape=RoundedCornerShape(50),color=colors.primaryContainer){
                    Box(Modifier.size(66.dp),contentAlignment=Alignment.Center){
                        if(verified){
                            Canvas(Modifier.size(42.dp)){
                                val w=size.width;val h=size.height
                                drawLine(colors.primary,Offset(w*.13f,h*.51f),Offset(w*.40f,h*.78f),5.dp.toPx(),StrokeCap.Round)
                                drawLine(colors.primary,Offset(w*.40f,h*.78f),Offset(w*.87f,h*.22f),5.dp.toPx(),StrokeCap.Round)
                            }
                        }else CircularProgressIndicator(Modifier.size(44.dp),strokeWidth=4.dp,color=colors.primary)
                    }
                }
                Text(if(trial!=null)"حسابك مؤهل للتجربة المجانية" else if(verified)"حسابك مصرّح له بالدخول" else "جارٍ التحقق من الحساب",style=MaterialTheme.typography.titleLarge,textAlign=TextAlign.Center)
                Text(if(trial!=null)"تم تفعيل تجربتك المجانية بنجاح. كل وظائف التطبيق متاحة." else if(verified)"تم التحقق من صلاحية الترخيص بنجاح." else "نتأكد من صلاحية الترخيص والجهاز.",
                    style=MaterialTheme.typography.bodySmall,textAlign=TextAlign.Center,color=colors.onSurfaceVariant)
                if(trial!=null){
                    Surface(shape=RoundedCornerShape(12.dp),color=colors.primaryContainer){
                        Text("متبقي "+licenseTrialRemaining(trial.remainingMillis()),Modifier.padding(horizontal=12.dp,vertical=4.dp),style=MaterialTheme.typography.labelLarge,color=colors.onPrimaryContainer)
                    }
                }
                if(verified)LinearProgressIndicator(progress={1f},modifier=Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(if(verified)"جارٍ فتح التطبيق" else "يرجى الانتظار لحظات",style=MaterialTheme.typography.labelMedium,color=if(verified)colors.primary else colors.onSurfaceVariant)
            }
        }
    }
}

/** Round the displayed trial time up to the nearest minute, never extend the signed deadline. */
internal fun licenseTrialRemaining(millis:Long):String{
    if(millis<=0)return "انتهت الصلاحية"
    val rounded=((millis+59999L)/60000L)*60000L
    if(rounded%86400000L==0L){
        val days=rounded/86400000L
        return when(days){1L->"يوم واحد";2L->"يومان";in 3L..10L->"$days أيام";else->"$days يومًا"}
    }
    return licenseRemaining(rounded)
}
