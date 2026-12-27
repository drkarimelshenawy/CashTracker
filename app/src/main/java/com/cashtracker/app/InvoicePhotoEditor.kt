package com.cashtracker.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Color as AndroidColor
import android.media.ExifInterface
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.*

/** Native, local adaptation of Sona3's image editor: bounded decode, rectangle
 * or perspective crop, lens, rotation, non-destructive preview and confirmation. */
internal object InvoicePhotoIO {
    const val MAX_SIDE=3000
    private const val MAX_BYTES=25L*1024*1024
    fun stage(c:Context,uri:Uri):File {
        CashVault.checkActive(c)
        val mime=c.contentResolver.getType(uri)
        return stageInput(c,mime){requireNotNull(c.contentResolver.openInputStream(uri))}
    }
    fun stageExisting(c:Context,f:File):File {
        CashVault.checkActive(c)
        val mime=when(f.extension){"jpg"->"image/jpeg";"png"->"image/png";"webp"->"image/webp";else->error("Unsupported image")}
        return stageInput(c,mime){f.inputStream()}
    }
    private fun stageInput(c:Context,mime:String?,open:()->java.io.InputStream):File {
        require(mime in setOf("image/jpeg","image/png","image/webp"))
        val suffix=when(mime){"image/png"->".png";"image/webp"->".webp";else->".jpg"}
        val f=File.createTempFile("invoice-editor-",suffix,File(c.cacheDir,"receipt-camera").apply{mkdirs()})
        try {
            open().use { input ->
                f.outputStream().use { output ->
                    val b=ByteArray(65536);var total=0L
                    while(true){val n=input.read(b);if(n<0)break;total+=n;require(total<=MAX_BYTES);output.write(b,0,n)}
                    require(total>0);output.fd.sync()
                }
            }
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeFile(f.path,bounds)
            require(bounds.outWidth>0&&bounds.outHeight>0&&bounds.outMimeType==mime)
            CashVault.checkActive(c)
            return f
        }catch(e:Exception){f.delete();throw e}
    }
    /** Remove abandoned cache copies only; never touch stored attachments. */
    fun cleanAbandoned(c:Context){
        CashVault.checkActive(c)
        val cutoff=System.currentTimeMillis()-24*60*60*1000L
        File(c.cacheDir,"receipt-camera").listFiles().orEmpty().filter{
            it.isFile && (it.name.startsWith("invoice-editor-")||it.name.startsWith("invoice-result-")) && it.lastModified()<cutoff
        }.forEach{it.delete()}
    }
    fun uri(c:Context,f:File):Uri {
        CashVault.checkActive(c)
        require(f.canonicalFile.parentFile==File(c.cacheDir,"receipt-camera").canonicalFile && f.isFile)
        // FileProvider roots are declared relative to the real app context,
        // not the account ContextWrapper's overridden cache directory.
        val base=if(c is CashVaultContext)c.baseContext else c
        return FileProvider.getUriForFile(base,base.packageName+".receipts",f)
    }
    fun decode(c:Context,f:File,maxSide:Int=MAX_SIDE):Bitmap {
        require(maxSide in 64..MAX_SIDE)
        CashVault.checkActive(c)
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(f.path,bounds)
        require(bounds.outWidth>0&&bounds.outHeight>0)
        var sample=1
        while(ceil(max(bounds.outWidth,bounds.outHeight).toDouble()/sample)>maxSide || (ceil(bounds.outWidth.toDouble()/sample)*ceil(bounds.outHeight.toDouble()/sample))>5_000_000)sample*=2
        val original=requireNotNull(BitmapFactory.decodeFile(f.path,BitmapFactory.Options().apply{inSampleSize=sample;inPreferredConfig=Bitmap.Config.ARGB_8888}))
        val orientation=runCatching{ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL)}.getOrDefault(1)
        val m=Matrix()
        when(orientation){
            2->m.setScale(-1f,1f);3->m.setRotate(180f);4->m.setScale(1f,-1f)
            5->{m.setRotate(90f);m.postScale(-1f,1f)}
            6->m.setRotate(90f)
            7->{m.setRotate(-90f);m.postScale(-1f,1f)}
            8->m.setRotate(-90f)
        }
        var result=original
        try{
            if(!m.isIdentity){result=Bitmap.createBitmap(original,0,0,original.width,original.height,m,true);if(result!==original)original.recycle()}
            CashVault.checkActive(c);return result
        }catch(e:Exception){result.recycle();if(result!==original&&!original.isRecycled)original.recycle();throw e}
    }
    fun encode(c:Context,bitmap:Bitmap):File {
        CashVault.checkActive(c)
        val out=File.createTempFile("invoice-result-",".jpg",File(c.cacheDir,"receipt-camera").apply{mkdirs()})
        try{out.outputStream().use{require(bitmap.compress(Bitmap.CompressFormat.JPEG,94,it));it.fd.sync()};require(out.length() in 1..MAX_BYTES);CashVault.checkActive(c);return out}
        catch(e:Exception){out.delete();throw e}
    }
    fun render(source:Bitmap,rotation:Int,points:FloatArray,enhance:Boolean):Bitmap {
        val rotate=Matrix().apply{setRotate(rotation.toFloat())}
        val bounds=RectF(0f,0f,source.width.toFloat(),source.height.toFloat())
        rotate.mapRect(bounds);rotate.postTranslate(-bounds.left,-bounds.top)
        val width=bounds.width().roundToInt();val height=bounds.height().roundToInt()
        val size=InvoiceCropGeometry.outputSize(points,width,height,MAX_SIDE)
        val src=points.clone();for(i in src.indices)src[i]*=if(i%2==0)width.toFloat() else height.toFloat()
        val dst=floatArrayOf(0f,0f,size[0].toFloat(),0f,size[0].toFloat(),size[1].toFloat(),0f,size[1].toFloat())
        val warp=Matrix();require(warp.setPolyToPoly(src,0,dst,0,4))
        rotate.postConcat(warp)
        val result=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888)
        try{
            val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if(enhance){
                val contrast=1.12f;val offset=128*(1-contrast)+6
                paint.colorFilter=ColorMatrixColorFilter(ColorMatrix(floatArrayOf(contrast,0f,0f,0f,offset,0f,contrast,0f,0f,offset,0f,0f,contrast,0f,offset,0f,0f,0f,1f,0f)))
            }
            Canvas(result).apply{drawColor(AndroidColor.WHITE);drawBitmap(source,rotate,paint)}
            return result
        }catch(e:Exception){result.recycle();throw e}
    }
}

private class InvoiceCropView(context:Context):View(context){
    var bitmap:Bitmap?=null
    var points=InvoiceCropGeometry.full()
    var rotation=0
    var free=false
    var onChange:(FloatArray)->Unit={}
    private var active=-1
    private val box=RectF()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val density=resources.displayMetrics.density
    private val green=AndroidColor.rgb(67,221,153)
    private fun imageMatrix(b:Bitmap):Matrix{
        val m=Matrix().apply{setRotate(rotation.toFloat())}
        val original=RectF(0f,0f,b.width.toFloat(),b.height.toFloat())
        val rotated=RectF(original);m.mapRect(rotated)
        val scale=min((width-24*density).coerceAtLeast(1f)/rotated.width(),(height-24*density).coerceAtLeast(1f)/rotated.height())
        m.postTranslate(-rotated.left,-rotated.top);m.postScale(scale,scale)
        val w=rotated.width()*scale;val h=rotated.height()*scale
        m.postTranslate((width-w)/2,(height-h)/2)
        box.set((width-w)/2,(height-h)/2,(width+w)/2,(height+h)/2)
        return m
    }
    private fun px(i:Int)=box.left+points[2*i]*box.width()
    private fun py(i:Int)=box.top+points[2*i+1]*box.height()
    override fun onDraw(c:Canvas){
        super.onDraw(c);val b=bitmap?:return;val m=imageMatrix(b)
        paint.color=AndroidColor.WHITE;paint.style=Paint.Style.FILL;c.drawBitmap(b,m,paint)
        val poly=Path().apply{moveTo(px(0),py(0));for(i in 1..3)lineTo(px(i),py(i));close()}
        val mask=Path().apply{fillType=Path.FillType.EVEN_ODD;addRect(box,Path.Direction.CW);addPath(poly)}
        paint.color=0x99000000.toInt();c.drawPath(mask,paint)
        paint.color=green;paint.style=Paint.Style.STROKE;paint.strokeWidth=2*density;c.drawPath(poly,paint)
        paint.style=Paint.Style.FILL
        for(i in 0..3){paint.color=AndroidColor.WHITE;c.drawCircle(px(i),py(i),8*density,paint);paint.color=green;c.drawCircle(px(i),py(i),5*density,paint)}
        if(active>=0){
            val r=44*density;val lx=if(px(active)>width/2)r+12*density else width-r-12*density;val ly=r+12*density
            c.save();c.clipPath(Path().apply{addCircle(lx,ly,r,Path.Direction.CW)})
            c.translate(lx,ly);c.scale(2.6f,2.6f);c.translate(-px(active),-py(active));c.drawBitmap(b,m,paint);c.restore()
            paint.style=Paint.Style.STROKE;paint.strokeWidth=2*density;paint.color=green;c.drawCircle(lx,ly,r,paint)
            c.drawLine(lx-10*density,ly,lx+10*density,ly,paint);c.drawLine(lx,ly-10*density,lx,ly+10*density,paint);paint.style=Paint.Style.FILL
        }
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(!isEnabled||bitmap==null||box.width()<=0||box.height()<=0)return false
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{val nearest=(0..3).minByOrNull{hypot(e.x-px(it),e.y-py(it))}?:return false
                if(hypot(e.x-px(nearest),e.y-py(nearest))>36*density)return false
                active=nearest;parent?.requestDisallowInterceptTouchEvent(true);invalidate();return true}
            MotionEvent.ACTION_MOVE->{if(active<0)return false;points=InvoiceCropGeometry.move(points,active,(e.x-box.left)/box.width(),(e.y-box.top)/box.height(),free);onChange(points.clone());invalidate();return true}
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{active=-1;parent?.requestDisallowInterceptTouchEvent(false);invalidate();performClick();return true}
        }
        return active>=0
    }
    override fun performClick():Boolean {super.performClick();return true}
}

@Composable internal fun InvoicePhotoAttachmentRow(file:File,index:Int,onOpen:()->Unit,onDelete:()->Unit){
    val context=LocalCashVault.current
    var thumb by remember(file){mutableStateOf<Bitmap?>(null)}
    LaunchedEffect(file){thumb=withContext(Dispatchers.IO){runCatching{InvoicePhotoIO.decode(context,file,192)}.getOrNull()}}
    Surface(shape=RoundedCornerShape(10.dp),color=MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.5f)){
        Row(Modifier.fillMaxWidth().padding(6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.weight(1f).clickable(onClick=onOpen),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.surface,RoundedCornerShape(6.dp)),contentAlignment=Alignment.Center){
                    thumb?.let{Image(it.asImageBitmap(),"صورة الفاتورة",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)}?:Text("صورة",style=MaterialTheme.typography.labelSmall)
                }
                Column{Text("صورة "+(index+1),style=MaterialTheme.typography.bodyMedium);Text("عرض وإدارة",color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelSmall)}
            }
            TextButton(onClick=onDelete){Text("حذف",color=MaterialTheme.colorScheme.error)}
        }
    }
}

@Composable internal fun InvoicePhotoViewer(file:File,onDismiss:()->Unit,onEdit:()->Unit,onReplace:()->Unit,onDelete:()->Unit){
    val context=LocalCashVault.current
    var bitmap by remember(file){mutableStateOf<Bitmap?>(null)}
    var failed by remember(file){mutableStateOf(false)}
    LaunchedEffect(file){try{bitmap=withContext(Dispatchers.IO){InvoicePhotoIO.decode(context,file)}}catch(e:Exception){failed=true}}
    var zoom by remember(file){mutableFloatStateOf(1f)};var pan by remember(file){mutableStateOf(Offset.Zero)}
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.surface){
            Column(Modifier.fillMaxSize().padding(12.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text("صورة الفاتورة",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge);TextButton(onClick=onDismiss){Text("إغلاق")}}
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().background(Color(0xFF111C23)).pointerInput(file){detectTransformGestures{_,delta,z,_->zoom=(zoom*z).coerceIn(1f,5f);pan=if(zoom==1f)Offset.Zero else Offset((pan.x+delta.x).coerceIn(-size.width*zoom,size.width*zoom),(pan.y+delta.y).coerceIn(-size.height*zoom,size.height*zoom))}},contentAlignment=Alignment.Center){
                    bitmap?.let{Image(it.asImageBitmap(),"صورة الفاتورة",Modifier.fillMaxSize().graphicsLayer{scaleX=zoom;scaleY=zoom;translationX=pan.x;translationY=pan.y},contentScale=ContentScale.Fit)}
                    if(bitmap==null){if(failed)Text("تعذر عرض الصورة",color=Color.White)else CircularProgressIndicator()}
                }
                Text("كبّر الصورة بإصبعين لمراجعة التفاصيل",style=MaterialTheme.typography.labelSmall,modifier=Modifier.padding(8.dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    Button(onClick=onEdit,modifier=Modifier.weight(1f),enabled=bitmap!=null){Text("تعديل القص")}
                    OutlinedButton(onClick=onReplace,modifier=Modifier.weight(1f)){Text("استبدال")}
                    TextButton(onClick=onDelete){Text("حذف",color=MaterialTheme.colorScheme.error)}
                }
            }
        }
    }
}

@Composable internal fun InvoicePhotoEditor(source:File,existing:Boolean,onDismiss:()->Unit,onSave:suspend (File)->Unit){
    val context=LocalCashVault.current
    var bitmap by remember(source){mutableStateOf<Bitmap?>(null)}
    var preview by remember(source){mutableStateOf<Bitmap?>(null)}
    var points by remember(source){mutableStateOf(InvoiceCropGeometry.full())}
    var rotation by remember(source){mutableIntStateOf(0)}
    var free by remember(source){mutableStateOf(false)}
    var enhance by remember(source){mutableStateOf(false)}
    var busy by remember(source){mutableStateOf(false)}
    var error by remember(source){mutableStateOf("")}
    val scope=rememberCoroutineScope()
    LaunchedEffect(source){try{bitmap=withContext(Dispatchers.IO){InvoicePhotoIO.decode(context,source)}}catch(e:Exception){error="تعذر فتح الصورة"}}
    fun renderPreview(){
        val b=bitmap?:return;busy=true;error=""
        val p=points.clone();val angle=rotation;val e=enhance
        scope.launch{try{preview=withContext(Dispatchers.Default){InvoicePhotoIO.render(b,angle,p,e)}}catch(ex:Exception){error="تعذر تطبيق القص؛ راجع حدود الصورة"}finally{busy=false}}
    }
    fun save(asIs:Boolean){
        if(busy)return;val result=preview;busy=true;error=""
        scope.launch{
            var temp:File?=null
            try{
                val f=if(asIs)source else withContext(Dispatchers.IO){InvoicePhotoIO.encode(context,requireNotNull(result)).also{temp=it}}
                onSave(f)
            }catch(ex:Exception){error="لم تُحفظ الصورة. لم يتم تعديل المرفق السابق. حاول مرة أخرى."}
            finally{temp?.delete();busy=false}
        }
    }
    Dialog(onDismissRequest={if(!busy)onDismiss()},properties=DialogProperties(usePlatformDefaultWidth=false,dismissOnBackPress=!busy,dismissOnClickOutside=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.surface){
            Column(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(if(preview==null)"ضبط صورة الفاتورة" else "معاينة النتيجة",style=MaterialTheme.typography.titleLarge);Text(if(preview==null)"اسحب الزوايا لضبط حدود المستند" else "راجع الصورة قبل اعتمادها",style=MaterialTheme.typography.bodySmall)};TextButton(onClick=onDismiss,enabled=!busy){Text("إلغاء")}}
                Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF111C23)),contentAlignment=Alignment.Center){
                    val b=bitmap
                    if(preview!=null)Image(requireNotNull(preview).asImageBitmap(),"معاينة القص",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                    else if(b!=null)AndroidView(factory={InvoiceCropView(it)},modifier=Modifier.fillMaxSize(),update={view->view.bitmap=b;view.points=points;view.rotation=rotation;view.free=free;view.onChange={points=it};view.isEnabled=!busy;view.invalidate()})
                    else if(error.isBlank())CircularProgressIndicator() else Text(error,color=Color.White)
                    if(busy)Surface(color=MaterialTheme.colorScheme.surface.copy(alpha=.94f)){Row(Modifier.padding(16.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){CircularProgressIndicator(Modifier.size(24.dp));Text("جاري المعالجة…")}}
                }
                if(preview==null){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        FilterChip(!free,{free=false;points=InvoiceCropGeometry.rectangle(points)},label={Text("قص عادي")},modifier=Modifier.weight(1f),enabled=!busy)
                        FilterChip(free,{free=true},label={Text("قص منظور")},modifier=Modifier.weight(1f),enabled=!busy)
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        OutlinedButton(onClick={rotation=(rotation+90)%360;points=InvoiceCropGeometry.rotateClockwise(points)},enabled=!busy){Text("تدوير 90°")}
                        FilterChip(enhance,{enhance=!enhance},label={Text("تحسين الوضوح")},enabled=!busy)
                        TextButton(onClick={rotation=0;points=InvoiceCropGeometry.full();enhance=false},enabled=!busy){Text("إعادة ضبط")}
                    }
                }
                if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton(onClick={if(preview!=null)preview=null else if(existing)onDismiss() else save(true)},modifier=Modifier.weight(1f),enabled=!busy&&bitmap!=null){Text(if(preview!=null)"تعديل الحدود" else if(existing)"بدون تغيير" else "كما هي")}
                    Button(onClick={if(preview==null)renderPreview()else save(false)},modifier=Modifier.weight(1.4f),enabled=!busy&&bitmap!=null){Text(if(preview==null)"تطبيق القص" else "اعتماد الصورة")}
                }
            }
        }
    }
}
