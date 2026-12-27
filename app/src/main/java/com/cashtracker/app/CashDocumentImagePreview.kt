package com.cashtracker.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp

/** Same pages as the PDF preview; export renders each at full printing resolution. */
@Composable
internal fun CashDocumentImagePreview(
    prepared:CollectionImageExport.Prepared,onDismiss:()->Unit,onSave:()->Unit
){
    var page by remember(prepared){mutableIntStateOf(0)}
    val bitmap=remember(prepared,page){runCatching{
        prepared.checkAllowed()
        ReceiptPreview.render(prepared.pdf,page)
    }.getOrNull()}
    DisposableEffect(bitmap){onDispose{bitmap?.recycle()}}
    AlertDialog(onDismissRequest=onDismiss,title={Text("معاينة صور الكشف")},
        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            if(bitmap!=null) Image(bitmap.asImageBitmap(),"صفحة ${page+1}",Modifier.fillMaxWidth().heightIn(max=420.dp))
            else Text("تعذر عرض الصفحة",color=MaterialTheme.colorScheme.error)
            if(prepared.pages>1)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                TextButton(onClick={page--},enabled=page>0){Text("السابق")}
                Text("${page+1} / ${prepared.pages}")
                TextButton(onClick={page++},enabled=page+1<prepared.pages){Text("التالي")}
            }
            Text(if(prepared.pages==1)"صورة PNG بجودة الطباعة (300 DPI)" else "${prepared.pages} صور PNG منفصلة بجودة الطباعة (300 DPI)",style=MaterialTheme.typography.bodySmall)
        }},
        confirmButton={Button(onClick=onSave,enabled=bitmap!=null){Text(if(prepared.pages==1)"حفظ الصورة" else "حفظ كل الصور")}},
        dismissButton={TextButton(onClick=onDismiss){Text("إلغاء")}})
}
