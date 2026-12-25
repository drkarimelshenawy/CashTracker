package com.cashtracker.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay

/** A non-modal, bounded notice only on the foreground home screen, never in collection entry. */
@Composable internal fun CashNoticePopup(eligible:Boolean,onOpenInbox:()->Unit){
    val context=LocalContext.current
    val revision by CashNoticeInbox.revision.collectAsState()
    var current by remember {mutableStateOf<CashNoticeInbox.Entry?>(null)}
    LaunchedEffect(eligible,revision){
        if(!eligible){current=null;return@LaunchedEffect}
        if(!AppCoreInstallation.enabled(context)){
            current=null
            return@LaunchedEffect
        }
        CashNoticeInbox.takePendingPopup(context)?.let{current=it}
    }
    LaunchedEffect(current?.id){
        if(current!=null){
            repeat(10){
                delay(1000)
                if(!AppCoreInstallation.enabled(context)){current=null;return@LaunchedEffect}
            }
            current=null
        }
    }
    current?.takeIf{eligible&&AppCoreInstallation.enabled(context)}?.let{notice->
        Popup(alignment=Alignment.TopCenter,onDismissRequest={current=null},
            properties=PopupProperties(focusable=false,dismissOnBackPress=false,dismissOnClickOutside=true)){
            Card(Modifier.padding(12.dp).widthIn(max=360.dp).fillMaxWidth(),
                elevation=CardDefaults.cardElevation(defaultElevation=8.dp)){
                Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Text("إشعار من CashTracker",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                    Text(notice.title,style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text(notice.body,maxLines=3,overflow=TextOverflow.Ellipsis)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                        TextButton(onClick={current=null;onOpenInbox()}){Text("عرض الإشعارات")}
                        TextButton(onClick={current=null}){Text("إغلاق")}
                    }
                }
            }
        }
    }
}
