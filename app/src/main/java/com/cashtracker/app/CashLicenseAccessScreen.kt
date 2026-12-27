package com.cashtracker.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlin.math.sin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** UI only. Until the runtime accepts a valid signed license, no business UI is mounted. */
@Composable internal fun CashLicenseAccessScreen(activity:ComponentActivity,onChanged:()->Unit){
    var code by remember{mutableStateOf("")}
    var codeMode by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    var verified by remember{mutableStateOf(false)}
    var trialInfo by remember{mutableStateOf<com.cashtracker.app.licensing.LeaseGate.DisplayInfo?>(null)}
    var leave by remember{mutableStateOf<String?>(null)}
    var supportFallback by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val ready=CashLicenseRuntime.configured()
    val account=GoogleAccountSession.current(activity)
    val presentation=CashLicensePresentation.status(CashLicenseRuntime.confirmedStatus(activity).name)
    val colors=MaterialTheme.colorScheme
    val type=MaterialTheme.typography
    val dark=colors.background.luminance()<0.35f
    val navy=Color(0xFF112F43)
    val green=if(dark) colors.primary else Color(0xFF00844F)
    val muted=colors.onSurfaceVariant
    // An account which was already signed in can reach this screen after an
    // app upgrade (the old lease is build-bound) or offline expiry. Try once
    // for the verified session before asking for a code; never grant access
    // unless the runtime validates a fresh signed lease.
    val accountEpoch=account?.let{GoogleAccountSession.vaultSessionEpoch(activity)}
    LaunchedEffect(accountEpoch,ready){
        val epoch=accountEpoch?:return@LaunchedEffect
        if(!ready||presentation.warning||busy)return@LaunchedEffect
        busy=true
        try {
            val accepted=withContext(Dispatchers.IO){
                runCatching{
                    if(GoogleAccountSession.vaultSessionEpoch(activity)!=epoch)return@runCatching false
                    if(!CashLicenseRuntime.active(activity))CashLicenseRuntime.authorize(activity,"")
                    CashLoginVerificationPolicy.verified(epoch,GoogleAccountSession.vaultSessionEpoch(activity),CashLicenseRuntime.active(activity))
                }.getOrDefault(false)
            }
            if(GoogleAccountSession.vaultSessionEpoch(activity)!=epoch)return@LaunchedEffect
            if(accepted){
                trialInfo=withContext(Dispatchers.IO){CashLicenseRuntime.settingsInfo(activity)?.lease?.takeIf{it.automaticTrial}}
                if(GoogleAccountSession.vaultSessionEpoch(activity)!=epoch)return@LaunchedEffect
                verified=true
                CashSyncPrefs.schedule(activity)
                delay(if(trialInfo!=null)2000L else 450L)
                if(withContext(Dispatchers.IO){CashLoginVerificationPolicy.verified(epoch,GoogleAccountSession.vaultSessionEpoch(activity),CashLicenseRuntime.active(activity))})onChanged()
                else { verified=false;trialInfo=null }
            }
        } finally { busy=false }
    }
    if(verified&&trialInfo!=null)CashLicenseLoginCheckDialog(true,trialInfo)
    if(leave!=null){
        val changing=leave=="change"
        AlertDialog(onDismissRequest={if(!busy)leave=null},
            title={Text(if(changing)"تغيير الحساب؟" else "تسجيل الخروج؟")},
            text={Text("سيتم تسجيل الخروج من الحساب الحالي. بيانات كل حساب محفوظة.")},
            confirmButton={TextButton(enabled=!busy,onClick={
                leave=null
                scope.launch{
                    busy=true
                    val result=runCatching{GoogleAccountSession.signOut(activity)}
                    busy=false
                    if(result.isSuccess||!GoogleAccountSession.verifiedForAccess(activity))onChanged() else message="تعذر تسجيل الخروج. حاول مرة أخرى."
                }
            }){Text("متابعة")}},
            dismissButton={TextButton(enabled=!busy,onClick={leave=null}){Text("إلغاء")}})
    }
    if(supportFallback){
        AlertDialog(onDismissRequest={supportFallback=false},title={Text("طلب التفعيل من الدعم")},
            text={Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text("لم يتم العثور على تطبيق بريد. يمكنك التواصل على:")
                Text(CashLicensePresentation.SUPPORT_EMAIL,style=type.bodyMedium.copy(textDirection=TextDirection.Ltr))
            }},confirmButton={TextButton(onClick={
                val clipboard=activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("CashTracker support",CashLicensePresentation.SUPPORT_EMAIL))
                supportFallback=false
            }){Text("نسخ البريد")}},dismissButton={TextButton(onClick={supportFallback=false}){Text("إغلاق")}})
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding(),contentAlignment=Alignment.TopCenter){
        // The normal portrait screen fits without scrolling. Preserve visibility for small displays,
        // large accessibility fonts and the keyboard instead of clipping controls.
        val compact=maxHeight<780.dp
        val gap=if(compact)4.dp else 6.dp
        val fallbackScroll=maxHeight<(if(codeMode||message.isNotBlank())730.dp else 685.dp)||LocalDensity.current.fontScale>1.2f
        val scrollState=rememberScrollState()
        val screen=Modifier.widthIn(max=480.dp).fillMaxWidth()
            .then(if(fallbackScroll)Modifier.verticalScroll(scrollState) else Modifier.fillMaxHeight())
            .padding(horizontal=18.dp,vertical=if(compact)4.dp else 6.dp)
        Column(screen,horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(gap)){
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)){
                    Image(painterResource(R.drawable.ct_mark),"CashTracker",Modifier.size(if(compact)40.dp else 48.dp),contentScale=ContentScale.Fit)
                    Text(buildAnnotatedString{
                        withStyle(SpanStyle(color=if(dark)colors.onBackground else navy)){append("Cash")}
                        withStyle(SpanStyle(color=green)){append("Tracker")}
                    },style=type.headlineSmall)
                }
            }
            Text("إدارة التحصيل وكشوف التوريد",style=type.labelMedium,color=muted)
            Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),color=navy){
                Row(Modifier.padding(horizontal=16.dp,vertical=if(compact)8.dp else 12.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        Text("إدارة الترخيص",style=type.labelMedium,color=Color(0xFFA4E2D3))
                        Text("تفعيل الترخيص",style=type.titleLarge,color=Color.White)
                        Text(if(verified)"تم التحقق من الترخيص بنجاح." else presentation.detail,style=type.bodySmall,color=Color(0xFFD4E0E7))
                        val badgeBg=if(verified)Color(0xFF185D48) else if(presentation.warning)Color(0xFF693F46) else Color(0xFF574B38)
                        val badgeFg=if(verified)Color(0xFFDAFFEC) else if(presentation.warning)Color(0xFFFFD9DD) else Color(0xFFFFE1A7)
                        Surface(shape=RoundedCornerShape(30.dp),color=badgeBg){
                            Row(Modifier.padding(horizontal=9.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                LicenseStatusDot(badgeFg,verified)
                                Text(if(verified)"تم التفعيل" else presentation.badge,style=type.labelSmall,color=badgeFg)
                            }
                        }
                    }
                    Surface(shape=RoundedCornerShape(15.dp),color=Color(0xFF1B4B4D)){
                        LicenseShieldMark(Modifier.size(54.dp).padding(4.dp),busy,verified)
                    }
                }
            }
            Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),
                colors=CardDefaults.cardColors(containerColor=colors.surface),border=androidx.compose.foundation.BorderStroke(1.dp,colors.outlineVariant)){
                Column(Modifier.padding(if(compact)9.dp else 12.dp),verticalArrangement=Arrangement.spacedBy(gap)){
                    Text("الحساب الحالي",style=type.labelMedium,color=muted)
                    Surface(shape=RoundedCornerShape(11.dp),color=colors.surfaceVariant){
                        Column(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=5.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                Surface(shape=RoundedCornerShape(10.dp),color=colors.surface){
                                    GoogleAccountMark(Modifier.size(34.dp).padding(7.dp))
                                }
                                Column(Modifier.weight(1f)){
                                    Text("حساب Google",style=type.labelMedium)
                                    Text(account?.email?:"لا يوجد حساب متاح",style=type.bodySmall.copy(textDirection=TextDirection.Ltr),
                                        maxLines=1,overflow=TextOverflow.Ellipsis,color=muted)
                                }
                            }
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                                TextButton(onClick={leave="change"},enabled=!busy,contentPadding=PaddingValues(horizontal=5.dp,vertical=0.dp)){
                                    Text("تغيير الحساب",style=type.labelSmall)
                                }
                                TextButton(onClick={leave="logout"},enabled=!busy,contentPadding=PaddingValues(horizontal=5.dp,vertical=0.dp)){
                                    Text("تسجيل الخروج",style=type.labelSmall,color=muted)
                                }
                            }
                        }
                    }
                    Text("اختر طريقة التفعيل",style=type.titleSmall)
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.surfaceVariant).padding(3.dp).selectableGroup(),
                        horizontalArrangement=Arrangement.spacedBy(3.dp)){
                        listOf(false to "بحساب Google",true to "بكود التفعيل").forEach{(mode,label)->
                            val selected=codeMode==mode
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                                .background(if(selected)colors.surface else Color.Transparent)
                                .selectable(selected=selected,enabled=!busy,role=Role.Tab,onClick={codeMode=mode;message=""})
                                .heightIn(min=46.dp).padding(horizontal=3.dp),contentAlignment=Alignment.Center){
                                Text(label,style=type.labelMedium,color=if(selected)green else muted)
                            }
                        }
                    }
                    if(codeMode){
                        OutlinedTextField(code,{code=it.take(64)},modifier=Modifier.fillMaxWidth(),singleLine=true,
                            label={Text("كود التفعيل")},textStyle=type.bodyMedium.copy(textDirection=TextDirection.Ltr),
                            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),enabled=!busy&&ready)
                    }else{
                        Text("لو تم إصدار ترخيص لحسابك، اضغط للتفعيل مباشرةً دون كود.",style=type.bodySmall,color=muted)
                    }
                    if(!ready)Text("خدمة التراخيص لم تُجهّز لهذا الإصدار بعد.",style=type.bodySmall,color=colors.error)
                    Button(onClick={
                        scope.launch{
                            busy=true;message=""
                            // The selected mode determines only the input; the signed license and
                            // identity checks remain exclusively in the existing runtime.
                            val input=if(codeMode)code else ""
                            val result=withContext(Dispatchers.IO){runCatching{CashLicenseRuntime.authorize(activity,input)}}
                            if(result.getOrDefault(false)){
                                // This visual confirmation is only displayed after the runtime has
                                // verified and saved the signed lease, never from a UI assumption.
                                trialInfo=withContext(Dispatchers.IO){CashLicenseRuntime.settingsInfo(activity)?.lease?.takeIf{it.automaticTrial}}
                                verified=true
                                CashSyncPrefs.schedule(activity)
                                delay(if(trialInfo!=null)2000L else 450L)
                                if(withContext(Dispatchers.IO){CashLoginVerificationPolicy.verified(accountEpoch,GoogleAccountSession.vaultSessionEpoch(activity),CashLicenseRuntime.active(activity))})onChanged()
                                else {verified=false;trialInfo=null;busy=false}
                            }else{
                                busy=false
                                message="تعذر تأكيد الترخيص. راجع الحساب أو الكود أو الاتصال وحاول مرة أخرى."
                            }
                        }
                    },enabled=ready&&!busy&&account!=null&&(!codeMode||code.isNotBlank()),
                        modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),shape=RoundedCornerShape(12.dp)){
                        if(busy&&!verified){CircularProgressIndicator(Modifier.size(19.dp),strokeWidth=2.dp,color=colors.onPrimary);Spacer(Modifier.width(8.dp))}
                        Text(if(verified)"تم التفعيل" else if(busy)"جاري التأكد…" else presentation.action,style=type.titleSmall)
                    }
                    if(message.isNotBlank())Text(message,style=type.bodySmall,color=colors.error)
                    else Text("يلزم اتصال بالإنترنت للتفعيل.",style=type.labelSmall,color=muted,modifier=Modifier.align(Alignment.CenterHorizontally))
                }
            }
            OutlinedCard(onClick={
                val uri=Uri.parse("mailto:"+CashLicensePresentation.SUPPORT_EMAIL+
                    "?subject="+Uri.encode(CashLicensePresentation.SUPPORT_SUBJECT)+
                    "&body="+Uri.encode(CashLicensePresentation.supportBody(account?.email,BuildConfig.VERSION_NAME)))
                // Open a draft only. The user reviews and sends it in their email application.
                try{activity.startActivity(Intent(Intent.ACTION_SENDTO,uri))}
                catch(_:ActivityNotFoundException){supportFallback=true}
                catch(_:SecurityException){supportFallback=true}
            },modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(13.dp),
                colors=CardDefaults.outlinedCardColors(containerColor=colors.surface),
                border=androidx.compose.foundation.BorderStroke(1.dp,green.copy(alpha=.55f))){
                Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text("معندكش ترخيص؟",style=type.labelSmall,color=muted)
                        Text("اطلب التفعيل من الدعم",style=type.titleSmall,color=green)
                    }
                    LicenseMailMark(Modifier.size(29.dp),green)
                }
            }
            Text("بياناتك محفوظة. عدم التفعيل لا يحذف بياناتك.",style=type.labelSmall,color=green)
            if(!fallbackScroll)Spacer(Modifier.weight(1f))
            LicenseDeveloperMark(dark,if(compact)44.dp else 58.dp)
            Text("Developed by K.A",style=type.labelSmall,color=muted)
        }
    }
}

@Composable private fun LicenseStatusDot(color:Color,verified:Boolean){
    val motion=rememberInfiniteTransition(label="license-status")
    val phase by motion.animateFloat(0f,1f,infiniteRepeatable(tween(2100,easing=LinearEasing),RepeatMode.Reverse),label="status-breath")
    Canvas(Modifier.size(9.dp)){drawCircle(color.copy(alpha=if(verified)1f else .60f+.40f*phase))}
}

@Composable private fun LicenseShieldMark(modifier:Modifier=Modifier,busy:Boolean,verified:Boolean){
    val tint=Color(0xFF9FE9CF)
    val motion=rememberInfiniteTransition(label="license-shield")
    val phase by motion.animateFloat(0f,1f,infiniteRepeatable(tween(3000,easing=LinearEasing)),label="shield-scan")
    val spin by motion.animateFloat(0f,360f,infiniteRepeatable(tween(1300,easing=LinearEasing)),label="shield-verification")
    Canvas(modifier){
        val w=size.width;val h=size.height
        val p=Path().apply{
            moveTo(w*.5f,h*.07f);lineTo(w*.86f,h*.23f);lineTo(w*.86f,h*.52f)
            quadraticBezierTo(w*.86f,h*.74f,w*.5f,h*.89f)
            quadraticBezierTo(w*.14f,h*.74f,w*.14f,h*.52f)
            lineTo(w*.14f,h*.23f);close()
        }
        if(!verified){
            val glow=(.08f+.10f*sin(phase*2f*Math.PI.toFloat())).coerceIn(.025f,.18f)
            drawCircle(tint.copy(alpha=glow),radius=w*.46f,style=Stroke(1.dp.toPx()))
            if(!busy&&phase<.65f){
                val y=h*(.08f+.85f*(phase/.65f))
                clipPath(p){
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent,tint.copy(alpha=.38f),Color.Transparent),
                        startY=y-h*.09f,endY=y+h*.09f),topLeft=Offset(0f,y-h*.09f),size=Size(w,h*.18f))
                    drawLine(tint.copy(alpha=.8f),Offset(0f,y),Offset(w,y),1.dp.toPx())
                }
            }
        }
        drawPath(p,tint,style=Stroke(width=2.dp.toPx()))
        if(verified){
            drawLine(tint,Offset(w*.30f,h*.49f),Offset(w*.44f,h*.63f),2.5.dp.toPx())
            drawLine(tint,Offset(w*.44f,h*.63f),Offset(w*.70f,h*.34f),2.5.dp.toPx())
        }else{
            drawRoundRect(tint,Offset(w*.35f,h*.45f),Size(w*.3f,h*.22f),CornerRadius(3.dp.toPx()),style=Stroke(1.8.dp.toPx()))
            drawArc(tint,180f,180f,false,Offset(w*.39f,h*.28f),Size(w*.22f,h*.31f),style=Stroke(1.8.dp.toPx()))
            if(busy)drawArc(tint,spin,86f,false,Offset(w*.035f,h*.035f),Size(w*.93f,h*.93f),style=Stroke(1.8.dp.toPx()))
        }
    }
}
@Composable private fun LicenseDeveloperMark(dark:Boolean,markSize:androidx.compose.ui.unit.Dp){
    val progress=remember{Animatable(0f)}
    LaunchedEffect(Unit){progress.animateTo(1f,tween(1400,easing=LinearEasing))}
    Box(Modifier.size(markSize),contentAlignment=Alignment.Center){
        Image(painterResource(if(dark)R.drawable.ka_dark else R.drawable.ka_light),"K.A",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
        Canvas(Modifier.fillMaxSize()){
            val p=progress.value
            if(p>0f&&p<1f){
                val alpha=(sin(p*Math.PI.toFloat())*.55f).coerceIn(0f,1f)
                val point=Offset(size.width*(.18f+.64f*p),size.height*(.70f-.37f*p))
                drawCircle(Color(0xFFFFD88A).copy(alpha=alpha*.35f),radius=4.dp.toPx(),center=point)
                drawLine(Color(0xFFFFE8B7).copy(alpha=alpha),point-Offset(3.dp.toPx(),0f),point+Offset(3.dp.toPx(),0f),1.dp.toPx())
                drawLine(Color(0xFFFFE8B7).copy(alpha=alpha),point-Offset(0f,3.dp.toPx()),point+Offset(0f,3.dp.toPx()),1.dp.toPx())
            }
        }
    }
}
@Composable private fun GoogleAccountMark(modifier:Modifier){
    Canvas(modifier){
        val sw=4.dp.toPx();val inset=sw/2
        val top=Offset(inset,inset);val span=Size(size.width-sw,size.height-sw)
        val colors=listOf(Color(0xFF4285F4),Color(0xFF34A853),Color(0xFFFBBC05),Color(0xFFEA4335))
        val angles=listOf(0f to 47f,47f to 93f,140f to 65f,205f to 110f)
        angles.forEachIndexed{i,(start,sweep)->drawArc(colors[i],start,sweep,false,top,span,style=Stroke(sw))}
        drawLine(colors[0],Offset(size.width*.5f,size.height*.5f),Offset(size.width-inset,size.height*.5f),sw)
    }
}
@Composable private fun LicenseMailMark(modifier:Modifier,color:Color){
    Canvas(modifier){
        val w=size.width;val h=size.height
        drawRoundRect(color,Offset(w*.07f,h*.14f),Size(w*.86f,h*.7f),CornerRadius(3.dp.toPx()),style=Stroke(2.dp.toPx()))
        drawLine(color,Offset(w*.1f,h*.18f),Offset(w*.5f,h*.53f),2.dp.toPx())
        drawLine(color,Offset(w*.5f,h*.53f),Offset(w*.9f,h*.18f),2.dp.toPx())
    }
}
