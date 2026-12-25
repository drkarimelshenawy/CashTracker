package com.cashtracker.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Foreground modal acknowledgement. Never interrupts active collection entry or onboarding. */
@Composable internal fun CashNoticePopup(eligible:Boolean,onOpenInbox:()->Unit,onOpenUpdate:(Long)->Unit){
    val context=LocalContext.current
    val revision by CashNoticeInbox.revision.collectAsState()
    var current by remember {mutableStateOf<CashNoticeInbox.Entry?>(null)}
    LaunchedEffect(eligible,revision,current?.id){
        if(!eligible||!AppCoreInstallation.enabled(context)){
            current=null
            return@LaunchedEffect
        }
        if(current?.let{CashNoticeInbox.isPending(context,it.id)}!=true){
            current=CashNoticeInbox.peekPendingPopup(context)
        }
    }
    current?.takeIf{eligible&&AppCoreInstallation.enabled(context)}?.let{notice->
        fun acknowledge(){
            CashNoticeInbox.acknowledgePopup(context,notice.id)
            current=null
        }
        Dialog(onDismissRequest={},properties=DialogProperties(dismissOnBackPress=false,dismissOnClickOutside=false)){
            Surface(shape=RoundedCornerShape(22.dp),color=MaterialTheme.colorScheme.surface,
                modifier=Modifier.fillMaxWidth().widthIn(max=420.dp)){
                Column(Modifier.padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Surface(shape=CircleShape,color=MaterialTheme.colorScheme.primaryContainer){
                        Box(Modifier.size(64.dp),contentAlignment=Alignment.Center){
                            Icon(painterResource(R.drawable.ct_notification),null,
                                modifier=Modifier.size(32.dp),tint=MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                    Text(if(notice.update)"تحديث CashTracker متاح" else "إشعار من CashTracker",
                        style=MaterialTheme.typography.titleLarge,textAlign=TextAlign.Center)
                    Column(Modifier.fillMaxWidth().heightIn(max=300.dp).verticalScroll(rememberScrollState()),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text(notice.title,style=MaterialTheme.typography.titleMedium,textAlign=TextAlign.Center)
                        Text(notice.body,style=MaterialTheme.typography.bodyMedium,textAlign=TextAlign.Center)
                    }
                    if(notice.update)Button(onClick={
                        acknowledge()
                        notice.id.removePrefix("update_").toLongOrNull()?.let(onOpenUpdate)
                    },modifier=Modifier.fillMaxWidth()){Text("عرض التحديث")}
                    if(notice.update)OutlinedButton(onClick=::acknowledge,modifier=Modifier.fillMaxWidth()){Text("تم")}
                    else Button(onClick=::acknowledge,modifier=Modifier.fillMaxWidth()){Text("تم")}
                }
            }
        }
    }
}
