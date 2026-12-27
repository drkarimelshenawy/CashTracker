package com.cashtracker.app

// Adapted from HatchTracker HatchDesign.kt (f4a12344a3b161493c33f8f06779e51e0c9204ff).

import androidx.compose.foundation.Image
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cashtracker.app.domain.CollectionSheet
import java.math.BigDecimal
import java.math.RoundingMode

internal fun cashColors(dark:Boolean)=if(dark)darkColorScheme(
    primary=Color(0xFF2BDBA1),onPrimary=Color(0xFF062A20),primaryContainer=Color(0xFF153E35),onPrimaryContainer=Color(0xFF83F3CA),
    secondary=Color(0xFF96CDBB),onSecondary=Color(0xFF10362C),secondaryContainer=Color(0xFF203D36),onSecondaryContainer=Color(0xFFD0F1E4),
    tertiary=Color(0xFF9FBAD0),tertiaryContainer=Color(0xFF233543),onTertiaryContainer=Color(0xFFCEE4F5),
    background=Color(0xFF0B151F),surface=Color(0xFF142431),surfaceVariant=Color(0xFF1C303D),
    surfaceContainer=Color(0xFF142431),surfaceContainerLow=Color(0xFF111F2B),surfaceContainerHigh=Color(0xFF1B2D3B),
    onBackground=Color(0xFFF2F6F9),onSurface=Color(0xFFF2F6F9),onSurfaceVariant=Color(0xFFB2C2CE),outline=Color(0xFF607582),outlineVariant=Color(0xFF2C414E)
)else lightColorScheme(
    primary=Color(0xFF008A55),onPrimary=Color.White,primaryContainer=Color(0xFFD9F5E9),onPrimaryContainer=Color(0xFF00533D),
    secondary=Color(0xFF082C50),secondaryContainer=Color(0xFFE0F1E9),onSecondaryContainer=Color(0xFF173D30),
    tertiary=Color(0xFF40667F),tertiaryContainer=Color(0xFFDCECF6),onTertiaryContainer=Color(0xFF16394F),
    background=Color(0xFFF2F6F7),surface=Color.White,surfaceVariant=Color(0xFFE9EFF1),
    surfaceContainer=Color(0xFFF0F5F5),surfaceContainerLow=Color.White,surfaceContainerHigh=Color(0xFFE6EEF0),
    onBackground=Color(0xFF152B3A),onSurface=Color(0xFF152B3A),onSurfaceVariant=Color(0xFF4D626E),outline=Color(0xFF82949D),outlineVariant=Color(0xFFD8E4E8)
)
/** A fixed sans-serif design family; preserve system font scaling and Arabic fallback. */
internal fun cashTypography():Typography{
    val t=Typography()
    return t.copy(
        displayLarge=t.displayLarge.copy(fontFamily=FontFamily.SansSerif),displayMedium=t.displayMedium.copy(fontFamily=FontFamily.SansSerif),displaySmall=t.displaySmall.copy(fontFamily=FontFamily.SansSerif),
        headlineLarge=t.headlineLarge.copy(fontFamily=FontFamily.SansSerif,fontWeight=FontWeight.Bold),headlineMedium=t.headlineMedium.copy(fontFamily=FontFamily.SansSerif,fontSize=22.sp,fontWeight=FontWeight.Bold),headlineSmall=t.headlineSmall.copy(fontFamily=FontFamily.SansSerif,fontWeight=FontWeight.SemiBold),
        titleLarge=t.titleLarge.copy(fontFamily=FontFamily.SansSerif,fontWeight=FontWeight.SemiBold),titleMedium=t.titleMedium.copy(fontFamily=FontFamily.SansSerif,fontWeight=FontWeight.SemiBold),titleSmall=t.titleSmall.copy(fontFamily=FontFamily.SansSerif,fontWeight=FontWeight.Medium),
        bodyLarge=t.bodyLarge.copy(fontFamily=FontFamily.SansSerif),bodyMedium=t.bodyMedium.copy(fontFamily=FontFamily.SansSerif),bodySmall=t.bodySmall.copy(fontFamily=FontFamily.SansSerif),
        labelLarge=t.labelLarge.copy(fontFamily=FontFamily.SansSerif),labelMedium=t.labelMedium.copy(fontFamily=FontFamily.SansSerif),labelSmall=t.labelSmall.copy(fontFamily=FontFamily.SansSerif)
    )
}
@Composable internal fun SectionTitle(label:String,modifier:Modifier=Modifier){Text(label,modifier=modifier,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)}
@Composable internal fun CashDivider(){HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)}
@Composable internal fun CashIconTile(id:Int){
    Surface(shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.primaryContainer,modifier=Modifier.size(38.dp)){
        Box(contentAlignment=Alignment.Center){Icon(painterResource(id),null,Modifier.size(22.dp),tint=MaterialTheme.colorScheme.onPrimaryContainer)}
    }
}
@Composable internal fun SummaryTiles(invoiceTotal:Pair<String,String>,paidTotal:Pair<String,String>,remainingTotal:Pair<String,String>,invoiceCount:Pair<String,String>){
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val single=maxWidth<280.dp||androidx.compose.ui.platform.LocalDensity.current.fontScale>1.4f
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            if(single){
                MetricTile(invoiceTotal,R.drawable.nav_reports,Modifier.fillMaxWidth());MetricTile(paidTotal,R.drawable.ht_box,Modifier.fillMaxWidth())
                MetricTile(remainingTotal,R.drawable.ht_storage,Modifier.fillMaxWidth());MetricTile(invoiceCount,R.drawable.nav_records,Modifier.fillMaxWidth())
            }else{
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){MetricTile(invoiceTotal,R.drawable.nav_reports,Modifier.weight(1f));MetricTile(paidTotal,R.drawable.ht_box,Modifier.weight(1f))}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){MetricTile(remainingTotal,R.drawable.ht_storage,Modifier.weight(1f));MetricTile(invoiceCount,R.drawable.nav_records,Modifier.weight(1f))}
            }
        }
    }
}
@Composable private fun MetricTile(data:Pair<String,String>,icon:Int,modifier:Modifier){
    Card(modifier=modifier,colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
        Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            CashIconTile(icon)
            Column(Modifier.weight(1f)){
                Text(data.first,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Text(data.second,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            }
        }
    }
}
@Composable internal fun ActionTile(label:String,icon:Int,modifier:Modifier=Modifier,primary:Boolean=false,action:()->Unit){
    Card(onClick=action,modifier=modifier,colors=CardDefaults.cardColors(containerColor=if(primary)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)){
        Row(Modifier.fillMaxWidth().heightIn(min=54.dp).padding(horizontal=8.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
            Icon(painterResource(icon),null,Modifier.size(26.dp),tint=MaterialTheme.colorScheme.primary)
            Text(label,modifier=Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,textAlign=TextAlign.Center,color=if(primary)MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
        }
    }
}
@Composable internal fun SettingsGroup(label:String,content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        SectionTitle(label)
        Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){Column(Modifier.padding(horizontal=10.dp),content=content)}
    }
}
@Composable internal fun SettingsRow(label:String,icon:Int,action:()->Unit){
    Surface(onClick=action,color=Color.Transparent,modifier=Modifier.fillMaxWidth()){
        Row(Modifier.heightIn(min=54.dp).padding(vertical=6.dp,horizontal=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            CashIconTile(icon)
            Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge)
            Text(if(LocalLayoutDirection.current==LayoutDirection.Rtl)"‹" else "›",style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Reusable content group, kept flat and readable in both themes. */
@Composable internal fun FormGroup(title:String,content:@Composable ColumnScope.()->Unit){
    Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface)){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            SectionTitle(title)
            content()
        }
    }
}
@Composable internal fun DetailLine(label:String,value:String){
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical=4.dp)){
        if(maxWidth<280.dp||androidx.compose.ui.platform.LocalDensity.current.fontScale>1.3f){Column(verticalArrangement=Arrangement.spacedBy(3.dp)){Text(label,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant);Text(value,style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Medium)}}else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value,Modifier.weight(2f),style=MaterialTheme.typography.bodyMedium.copy(textDirection=androidx.compose.ui.text.style.TextDirection.Content),fontWeight=FontWeight.Medium,textAlign=TextAlign.End)
        }
    }
}
@Composable internal fun PageHeading(title:String,subtitle:String){
    val largeText=androidx.compose.ui.platform.LocalDensity.current.fontScale>1.3f
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(1.dp)){
        Text(title,style=MaterialTheme.typography.titleLarge.copy(fontSize=19.sp,lineHeight=24.sp),
            maxLines=if(largeText)3 else 2,overflow=TextOverflow.Ellipsis)
        if(subtitle.isNotBlank())Text(subtitle,style=MaterialTheme.typography.bodySmall,
            color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=if(largeText)3 else 2,overflow=TextOverflow.Ellipsis)
    }
}

/** One accessible, direction-aware back affordance used throughout CashTracker. */
@Composable internal fun CashBackButton(onBack:()->Unit,enabled:Boolean=true){
    FilledTonalIconButton(
        onClick=onBack,enabled=enabled,modifier=Modifier.size(48.dp),
        shape=RoundedCornerShape(10.dp),
        colors=IconButtonDefaults.filledTonalIconButtonColors(
            containerColor=MaterialTheme.colorScheme.primaryContainer,
            contentColor=MaterialTheme.colorScheme.onPrimaryContainer)
    ){Icon(painterResource(R.drawable.ct_back),contentDescription="رجوع",modifier=Modifier.size(22.dp))}
}
@Composable internal fun CashSubpageHeader(title:String,subtitle:String,onBack:()->Unit,enabled:Boolean=true){
    val largeText=androidx.compose.ui.platform.LocalDensity.current.fontScale>1.3f
    Surface(color=MaterialTheme.colorScheme.surface,modifier=Modifier.fillMaxWidth()){
        Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=2.dp),
            horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
            CashBackButton(onBack,enabled)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)){
                Text(title,style=MaterialTheme.typography.titleMedium.copy(lineHeight=20.sp),
                    maxLines=if(largeText)3 else 2,overflow=TextOverflow.Ellipsis)
                if(subtitle.isNotBlank())Text(subtitle,style=MaterialTheme.typography.bodySmall,
                    color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=if(largeText)3 else 2,overflow=TextOverflow.Ellipsis)
            }
        }
    }
    CashDivider()
}

/** Preserve the two-tone English wordmark physically left and the theme control right.
 * Measure the wordmark and account name at the real system font scale.
 * At narrow widths or large fonts the account moves to its own accessible line. */
@Composable internal fun CompactCashHeader(agent:String,toggle:()->Unit,onAccount:()->Unit={}){
    val dark=MaterialTheme.colorScheme.background.luminance()<0.25f
    val asset=R.drawable.ct_mark
    val brandColor=MaterialTheme.colorScheme.primary
    val wordmark=remember(brandColor){
        androidx.compose.ui.text.buildAnnotatedString {
            append("Cash")
            pushStyle(androidx.compose.ui.text.SpanStyle(color=brandColor))
            append("Tracker")
            pop()
        }
    }
    val brandStyle=MaterialTheme.typography.titleLarge.copy(fontSize=18.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold)
    val profileStyle=MaterialTheme.typography.labelMedium.copy(fontWeight=FontWeight.Medium)
    val profileText=agent.trim().ifBlank{"الحساب"}
    val density=androidx.compose.ui.platform.LocalDensity.current
    val largeText=density.fontScale>1.3f
    val measurer=androidx.compose.ui.text.rememberTextMeasurer()
    val brandWidth=with(density){measurer.measure(wordmark,style=brandStyle,softWrap=false,maxLines=1,layoutDirection=LayoutDirection.Ltr).size.width.toDp()}+2.dp
    val nameWidth=(with(density){measurer.measure(androidx.compose.ui.text.AnnotatedString(profileText),style=profileStyle,softWrap=false,maxLines=1,layoutDirection=LayoutDirection.Rtl).size.width.toDp()}+16.dp).coerceAtLeast(48.dp)
    val themeLabel=if(dark)"التبديل إلى الوضع الفاتح" else "التبديل إلى الوضع الداكن"
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
        Surface(modifier=Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.surface){
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=1.dp)){
                // 34 dp logo + 5 dp brand gap + 48 dp theme touch target + row gaps.
                val headerWidth=maxWidth
                val availableForName=(headerWidth-brandWidth-99.dp).coerceAtLeast(0.dp)
                val inline=!largeText&&availableForName>=nameWidth
                Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(2.dp)){
                    Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                            Surface(shape=RoundedCornerShape(8.dp),color=Color.White){Image(painterResource(asset),null,Modifier.size(34.dp))}
                            Text(wordmark,modifier=Modifier.weight(1f,fill=false),style=brandStyle,maxLines=if(largeText)3 else 2,overflow=TextOverflow.Ellipsis)
                        }
                        if(inline)AgentHeaderCard(profileText,true,profileStyle,Modifier.widthIn(max=availableForName),maxLines=1,onClick=onAccount)
                        IconButton(onClick=toggle,modifier=Modifier.size(48.dp).semantics{contentDescription=themeLabel}){
                            Text(if(dark)"☀" else "☾",fontSize=22.sp,color=if(dark)Color(0xFFEBC66B) else Color(0xFF9D7421),modifier=Modifier.clearAndSetSemantics{})
                        }
                    }
                    if(!inline){
                        AgentHeaderCard(profileText,true,profileStyle,Modifier.align(Alignment.End).widthIn(max=headerWidth),maxLines=if(largeText)3 else 2,onClick=onAccount)
                    }
                }
            }
        }
    }
    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
}

@Composable private fun AgentHeaderCard(label:String,arabic:Boolean,style:androidx.compose.ui.text.TextStyle,modifier:Modifier=Modifier,maxLines:Int=2,onClick:()->Unit={}){
    CompositionLocalProvider(LocalLayoutDirection provides if(arabic)LayoutDirection.Rtl else LayoutDirection.Ltr){
        Surface(onClick=onClick,modifier=modifier.semantics{contentDescription="الحساب: "+label},shape=RoundedCornerShape(9.dp),color=MaterialTheme.colorScheme.surfaceContainerLow,
            border=androidx.compose.foundation.BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
            Text(label,modifier=Modifier.padding(horizontal=8.dp,vertical=4.dp),
                style=style.copy(textDirection=androidx.compose.ui.text.style.TextDirection.Content),
                color=MaterialTheme.colorScheme.onSurface,textAlign=TextAlign.Start,maxLines=maxLines,overflow=TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun DateField(label:String,value:String,change:(String)->Unit,ar:Boolean,modifier:Modifier=Modifier.fillMaxWidth(),enabled:Boolean=true){
    var open by remember{mutableStateOf(false)}
    OutlinedButton(enabled=enabled,onClick={open=true},modifier=modifier,shape=RoundedCornerShape(12.dp),contentPadding=PaddingValues(horizontal=8.dp,vertical=8.dp)){Column(horizontalAlignment=Alignment.CenterHorizontally){Text(label,style=MaterialTheme.typography.labelSmall);Text(value,style=MaterialTheme.typography.labelMedium,maxLines=1)}}
    if(open){
        val d=runCatching{java.time.LocalDate.parse(value)}.getOrDefault(java.time.LocalDate.now())
        val state=rememberDatePickerState(initialSelectedDateMillis=d.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest={open=false},confirmButton={TextButton(enabled=enabled&&state.selectedDateMillis!=null,onClick={
            state.selectedDateMillis?.let{change(java.time.Instant.ofEpochMilli(it).atOffset(java.time.ZoneOffset.UTC).toLocalDate().toString())};open=false
        }){Text(if(ar)"تأكيد" else "Confirm")}},dismissButton={TextButton(onClick={open=false}){Text(if(ar)"إلغاء" else "Cancel")}}){DatePicker(state=state)}
    }
}


internal fun cashMoney(value: BigDecimal): String =
    java.text.NumberFormat.getNumberInstance(java.util.Locale.US).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = maxOf(2,value.scale().coerceAtLeast(0))
    }.format(value) + " ج.م"

/** Real values only. No synthetic amounts or assumed collection progress. */
@Composable internal fun CashLedgerSummary(title:String,total:BigDecimal,paid:BigDecimal,count:Int,compact:Boolean=false,remittance:CollectionSheet?=null,onRemit:(()->Unit)?=null){
    val remaining=remittance?.outstandingCustomers ?: (total-paid)
    val small=MaterialTheme.typography.labelMedium
    if(compact){
        Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),
            colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),
            border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                    Text("$count فاتورة",style=small,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                BoxWithConstraints(Modifier.fillMaxWidth()){
                    if(maxWidth<290.dp||androidx.compose.ui.platform.LocalDensity.current.fontScale>1.3f){
                        Column(verticalArrangement=Arrangement.spacedBy(2.dp)){
                            DetailLine("الفواتير",cashMoney(total));DetailLine("التحصيل",cashMoney(paid));DetailLine("متبقي على العملاء",cashMoney(remaining))
                        }
                    }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        CompactCashMetric("الفواتير",cashMoney(total),Modifier.weight(1f))
                        CompactCashMetric("التحصيل",cashMoney(paid),Modifier.weight(1f),MaterialTheme.colorScheme.primary)
                        CompactCashMetric("متبقي على العملاء",cashMoney(remaining),Modifier.weight(1f))
                    }
                }
            }
        }
    }else{
        val navy=Color(0xFF102D43)
        val light=Color(0xFFD4E4EC)
        val emerald=Color(0xFF70E0B6)
        val gold=Color(0xFFFFD68A)
        val divider=Color(0xFF476177)
        val fraction=if(total.signum()>0)paid.divide(total,4,RoundingMode.HALF_UP).toFloat().coerceIn(0f,1f) else 0f
        Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),colors=CardDefaults.cardColors(containerColor=navy,contentColor=Color.White)){
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=10.dp)){
                val availableWidth=maxWidth
                val stacked=availableWidth<250.dp||androidx.compose.ui.platform.LocalDensity.current.fontScale>1.35f
                Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                        Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold,color=Color.White)
                        Text("$count فاتورة",style=small,color=light)
                    }
                    val amountStyle=MaterialTheme.typography.headlineMedium.copy(fontSize=24.sp,lineHeight=28.sp)
                    if(stacked){
                        Text("إجمالي التحصيل",style=small,color=light)
                        Text(cashMoney(paid),style=amountStyle,fontWeight=FontWeight.Bold,color=Color.White)
                    }else{
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                            Text("إجمالي التحصيل",Modifier.weight(1f),style=small,color=light)
                            Text(cashMoney(paid),Modifier.weight(1.5f),style=amountStyle,fontWeight=FontWeight.Bold,color=Color.White,textAlign=TextAlign.End)
                        }
                    }
                    HorizontalDivider(color=divider)
                    if(stacked){
                        Column(verticalArrangement=Arrangement.spacedBy(3.dp)){
                            HomeLedgerMetric("إجمالي الفواتير",cashMoney(total),Modifier.fillMaxWidth(),Color.White,light)
                            HomeLedgerMetric("متبقي على العملاء",cashMoney(remaining),Modifier.fillMaxWidth(),Color.White,light)
                        }
                    }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        HomeLedgerMetric("إجمالي الفواتير",cashMoney(total),Modifier.weight(1f),Color.White,light)
                        HomeLedgerMetric("متبقي على العملاء",cashMoney(remaining),Modifier.weight(1f),Color.White,light)
                    }
                    if(total.signum()>0){
                        val percent="نسبة التحصيل "+(fraction*100).toInt()+"%"
                        if(stacked){
                            Text(percent,style=small,color=light)
                            LinearProgressIndicator(progress={fraction},modifier=Modifier.fillMaxWidth().height(4.dp),color=emerald,trackColor=divider)
                        }else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Text(percent,style=MaterialTheme.typography.labelSmall,color=light)
                            LinearProgressIndicator(progress={fraction},modifier=Modifier.weight(1f).height(4.dp),color=emerald,trackColor=divider)
                        }
                    }
                    if(remittance!=null){
                        if(remittance.customerCredit.signum()>0){
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                                Text("زيادة سداد العملاء",Modifier.weight(1f),style=MaterialTheme.typography.labelSmall,color=light)
                                Text(cashMoney(remittance.customerCredit),style=small,color=gold,textAlign=TextAlign.End)
                            }
                        }
                        HorizontalDivider(color=divider)
                        val remitLabel=if(remittance.excessRemittance.signum()>0)"زيادة توريد" else "متبقي للتوريد"
                        val remitValue=cashMoney(if(remittance.excessRemittance.signum()>0)remittance.excessRemittance else remittance.pendingRemittance)
                        val remitColor=if(remittance.remittanceBalance.signum()==0)emerald else gold
                        if(stacked){
                            Column(verticalArrangement=Arrangement.spacedBy(3.dp)){
                                HomeLedgerMetric("تم التوريد",cashMoney(remittance.remitted),Modifier.fillMaxWidth(),emerald,light)
                                HomeLedgerMetric(remitLabel,remitValue,Modifier.fillMaxWidth(),remitColor,light)
                            }
                        }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            HomeLedgerMetric("تم التوريد",cashMoney(remittance.remitted),Modifier.weight(1f),emerald,light)
                            HomeLedgerMetric(remitLabel,remitValue,Modifier.weight(1f),remitColor,light)
                        }
                        // No disabled placeholder: fully supplied or empty reports end at the status.
                        val canRemit=onRemit!=null&&remittance.pendingRemittance.signum()>0
                        if(canRemit){
                            if(stacked||availableWidth<290.dp){
                                RemittanceBadge(remittance)
                                HomeLedgerRemittanceButton(Modifier.fillMaxWidth(),onRemit!!)
                            }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                                Box(Modifier.weight(1f)){RemittanceBadge(remittance)}
                                HomeLedgerRemittanceButton(Modifier.weight(1f),onRemit!!)
                            }
                        }else RemittanceBadge(remittance)
                    }
                }
            }
        }
    }
}
/** A small two-line metric with no minimum height, allowing Arabic and amounts to wrap. */
@Composable private fun HomeLedgerMetric(label:String,value:String,modifier:Modifier,ink:Color,muted:Color){
    Column(modifier,verticalArrangement=Arrangement.spacedBy(1.dp)){
        Text(label,style=MaterialTheme.typography.labelSmall,color=muted)
        Text(value,style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Bold,color=ink)
    }
}
@Composable private fun HomeLedgerRemittanceButton(modifier:Modifier,onRemit:()->Unit){
    Button(onClick=onRemit,modifier=modifier.heightIn(min=44.dp),shape=RoundedCornerShape(9.dp),contentPadding=PaddingValues(horizontal=8.dp,vertical=6.dp)){
        Text("توريد الفاتورة",style=MaterialTheme.typography.labelMedium)
    }
}
/** The two central tasks stay compact and equally reachable from home. */
@Composable internal fun CashHomeActions(onAdd:()->Unit,onPrint:()->Unit){
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val stacked=maxWidth<280.dp||androidx.compose.ui.platform.LocalDensity.current.fontScale>1.3f
        if(stacked) Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            CashAddAction(Modifier.fillMaxWidth(),onAdd)
            CashPrintAction(Modifier.fillMaxWidth(),onPrint)
        } else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            CashAddAction(Modifier.weight(1f),onAdd)
            CashPrintAction(Modifier.weight(1f),onPrint)
        }
    }
}
@Composable private fun CashAddAction(modifier:Modifier,action:()->Unit){
    Button(onClick=action,modifier=modifier.heightIn(min=48.dp),shape=RoundedCornerShape(12.dp),contentPadding=PaddingValues(horizontal=8.dp,vertical=8.dp)){
        Icon(painterResource(R.drawable.ht_add),null,Modifier.size(21.dp))
        Spacer(Modifier.width(6.dp))
        Text("إضافة تحصيل",style=MaterialTheme.typography.labelLarge)
    }
}
@Composable private fun CashPrintAction(modifier:Modifier,action:()->Unit){
    OutlinedButton(onClick=action,modifier=modifier.heightIn(min=48.dp),shape=RoundedCornerShape(12.dp),border=BorderStroke(1.5.dp,MaterialTheme.colorScheme.onSurface),
        colors=ButtonDefaults.outlinedButtonColors(contentColor=MaterialTheme.colorScheme.onSurface),contentPadding=PaddingValues(horizontal=8.dp,vertical=8.dp)){
        Icon(painterResource(R.drawable.ct_print),null,Modifier.size(21.dp))
        Spacer(Modifier.width(6.dp))
        Text("طباعة كشف",style=MaterialTheme.typography.labelLarge)
    }
}
@Composable internal fun CompactCashMetric(label:String,value:String,modifier:Modifier=Modifier,
    ink:Color=MaterialTheme.colorScheme.onSurface,muted:Color=MaterialTheme.colorScheme.onSurfaceVariant){
    Column(modifier,verticalArrangement=Arrangement.spacedBy(3.dp)){
        Text(label,style=MaterialTheme.typography.labelSmall,color=muted)
        Text(value,style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.Bold,color=ink)
    }
}
@Composable internal fun CashSavedSheetCard(sheet:CollectionSheet,print:(()->Unit)?=null,delete:(()->Unit)?=null,remit:(()->Unit)?=null,history:(()->Unit)?=null,open:()->Unit){
    val hasRemittance=remit!=null||history!=null
    val remitLabel=if(sheet.excessRemittance.signum()>0)"زيادة توريد" else "متبقي للتوريد"
    val remitValue=cashMoney(if(sheet.excessRemittance.signum()>0)sheet.excessRemittance else sheet.pendingRemittance)
    val colors=MaterialTheme.colorScheme
    val actions=buildList{
        if(remit!=null&&sheet.pendingRemittance.signum()>0)add(SavedSheetAction("توريد الكشف",remit,primary=true))
        if(history!=null&&sheet.remittances.isNotEmpty())add(SavedSheetAction("الوصولات",history,outlined=true))
        if(print!=null)add(SavedSheetAction("طباعة / PDF",print))
        if(delete!=null)add(SavedSheetAction("حذف الكشف",delete,destructive=true))
    }
    Card(onClick=open,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp),
         colors=CardDefaults.cardColors(containerColor=colors.surface),
         border=BorderStroke(1.dp,colors.outlineVariant)){
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=8.dp)){
            val fontScale=androidx.compose.ui.platform.LocalDensity.current.fontScale
            val availableWidth=maxWidth
            val stacked=availableWidth<250.dp||fontScale>1.35f
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    Text("كشف "+sheet.number.ifBlank{"بدون رقم"},Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold)
                    if(hasRemittance&&!stacked)RemittanceBadge(sheet)
                    Text("‹",style=MaterialTheme.typography.titleMedium,color=colors.primary)
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(sheet.date.toString()+" · "+sheet.agentName,Modifier.weight(1f),style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                    Text("${sheet.invoices.size} فاتورة",style=MaterialTheme.typography.labelSmall,color=colors.onSurfaceVariant)
                }
                if(hasRemittance&&stacked)RemittanceBadge(sheet)
                CashDivider()
                if(stacked){
                    Column(verticalArrangement=Arrangement.spacedBy(2.dp)){
                        if(hasRemittance)DetailLine("إجمالي الفواتير",cashMoney(sheet.total))
                        DetailLine("المحصل",cashMoney(sheet.paid))
                        DetailLine("متبقي على العملاء",cashMoney(sheet.outstandingCustomers))
                    }
                }else if(hasRemittance&&availableWidth>=320.dp&&fontScale<=1.2f){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        HomeLedgerMetric("إجمالي الفواتير",cashMoney(sheet.total),Modifier.weight(1f),colors.onSurface,colors.onSurfaceVariant)
                        HomeLedgerMetric("المحصل",cashMoney(sheet.paid),Modifier.weight(1f),colors.primary,colors.onSurfaceVariant)
                        HomeLedgerMetric("على العملاء",cashMoney(sheet.outstandingCustomers),Modifier.weight(1f),colors.onSurface,colors.onSurfaceVariant)
                    }
                }else{
                    if(hasRemittance)DetailLine("إجمالي الفواتير",cashMoney(sheet.total))
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        HomeLedgerMetric("المحصل",cashMoney(sheet.paid),Modifier.weight(1f),colors.primary,colors.onSurfaceVariant)
                        HomeLedgerMetric("على العملاء",cashMoney(sheet.outstandingCustomers),Modifier.weight(1f),colors.onSurface,colors.onSurfaceVariant)
                    }
                }
                if(hasRemittance){
                    CashDivider()
                    val pendingColor=if(sheet.remittanceBalance.signum()!=0)colors.error else colors.primary
                    if(stacked){
                        Column(verticalArrangement=Arrangement.spacedBy(2.dp)){
                            DetailLine("تم التوريد",cashMoney(sheet.remitted))
                            DetailLine(remitLabel,remitValue)
                        }
                    }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        HomeLedgerMetric("تم التوريد",cashMoney(sheet.remitted),Modifier.weight(1f),colors.primary,colors.onSurfaceVariant)
                        HomeLedgerMetric(remitLabel,remitValue,Modifier.weight(1f),pendingColor,colors.onSurfaceVariant)
                    }
                }
                if(actions.isNotEmpty()){
                    val columns=when{
                        stacked->1
                        actions.size==4&&availableWidth>=350.dp&&fontScale<=1.1f->4
                        actions.size==3&&availableWidth>=280.dp&&fontScale<=1.2f->3
                        else->2
                    }
                    actions.chunked(columns).forEach{items->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically){
                            items.forEach{action->SavedSheetActionButton(action,Modifier.weight(1f))}
                        }
                    }
                }
            }
        }
    }
}
private data class SavedSheetAction(val label:String,val onClick:()->Unit,val primary:Boolean=false,val outlined:Boolean=false,val destructive:Boolean=false)
@Composable private fun SavedSheetActionButton(action:SavedSheetAction,modifier:Modifier){
    val size=modifier.heightIn(min=44.dp)
    val padding=PaddingValues(horizontal=4.dp,vertical=4.dp)
    if(action.primary)Button(onClick=action.onClick,modifier=size,shape=RoundedCornerShape(9.dp),contentPadding=padding){Text(action.label,style=MaterialTheme.typography.labelSmall,textAlign=TextAlign.Center)}
    else if(action.outlined)OutlinedButton(onClick=action.onClick,modifier=size,shape=RoundedCornerShape(9.dp),contentPadding=padding){Text(action.label,style=MaterialTheme.typography.labelSmall,textAlign=TextAlign.Center)}
    else TextButton(onClick=action.onClick,modifier=size,contentPadding=padding){Text(action.label,style=MaterialTheme.typography.labelSmall,color=if(action.destructive)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,textAlign=TextAlign.Center)}
}
@Composable internal fun CashEmptyState(title:String,body:String,icon:Int=R.drawable.nav_records){
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),
         border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
        Column(Modifier.fillMaxWidth().padding(vertical=22.dp,horizontal=12.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(5.dp)){
            CashIconTile(icon)
            Text(title,style=MaterialTheme.typography.titleMedium,textAlign=TextAlign.Center)
            Text(body,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center)
        }
    }
}
@Composable internal fun CashAgentProfileCard(name:String,code:String,edit:()->Unit){
    val largeText=androidx.compose.ui.platform.LocalDensity.current.fontScale>1.3f
    Card(onClick=edit,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp),
         colors=CardDefaults.cardColors(containerColor=Color(0xFF102D43),contentColor=Color.White)){
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=10.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
            CashIconTile(R.drawable.ht_person)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)){
                Text("المندوب",style=MaterialTheme.typography.labelSmall,color=Color(0xFFD4E4EC))
                Text(name.ifBlank{"إعداد بيانات المندوب"},style=MaterialTheme.typography.titleSmall,color=Color.White,
                    maxLines=if(largeText)3 else 2,overflow=TextOverflow.Ellipsis)
                if(code.isNotBlank())Text("الكود: "+code,style=MaterialTheme.typography.labelSmall,color=Color(0xFFD4E4EC),
                    maxLines=if(largeText)2 else 1,overflow=TextOverflow.Ellipsis)
            }
            Text("تعديل",style=MaterialTheme.typography.labelMedium,color=Color(0xFF70E0B6))
        }
    }
}

/** Explicit text-field traversal, independent of RTL layout and clickable controls. */
internal fun cashKeyboardActions(action:()->Unit)=KeyboardActions(onNext={action()},onDone={action()})
internal fun Modifier.cashEnter(action:()->Unit)=onPreviewKeyEvent{event->
    if(!event.isShiftPressed&&(event.key==Key.Enter||event.key==Key.NumPadEnter)){
        if(event.type==KeyEventType.KeyDown)action()
        true
    }else false
}
@Composable internal fun cashFinishInput():()->Unit{
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    return {focus.clearFocus();keyboard?.hide()}
}
