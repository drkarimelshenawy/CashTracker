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

internal enum class CashLoginLicensePhase { IDLE, CHECKING, VERIFIED, ALLOWED, BLOCKED }

/** Presentation only. VERIFIED is emitted only by the caller after a valid signed lease exists. */
@Composable internal fun CashLicenseLoginCheckDialog(verified:Boolean){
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
                Text(if(verified)"حسابك مصرّح له بالدخول" else "جارٍ التحقق من الحساب",style=MaterialTheme.typography.titleLarge,textAlign=TextAlign.Center)
                Text(if(verified)"تم التحقق من صلاحية الترخيص بنجاح." else "نتأكد من صلاحية الترخيص والجهاز.",
                    style=MaterialTheme.typography.bodySmall,textAlign=TextAlign.Center,color=colors.onSurfaceVariant)
                if(verified)LinearProgressIndicator(progress={1f},modifier=Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(if(verified)"جارٍ فتح التطبيق" else "يرجى الانتظار لحظات",style=MaterialTheme.typography.labelMedium,color=if(verified)colors.primary else colors.onSurfaceVariant)
            }
        }
    }
}
