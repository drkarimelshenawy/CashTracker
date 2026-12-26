package com.cashtracker.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.AtomicFile
import java.io.*

/**
 * A personal signature is a user-selected image, not a generated or verified signature.
 * Stored only in app-private local storage, bound to the exact representative name/code.
 * It is deliberately outside data backup, sync, and AppCore paths.
 */
internal class AgentSignatureStore(private val context:Context){
    private val lock=signatureLock
    companion object { private val signatureLock=Any() }
    private val file=AtomicFile(File(context.filesDir,"agent-personal-signature.bin"))
    private data class Saved(val name:String,val code:String,val png:ByteArray)

    fun matching(name:String,code:String):ByteArray?=synchronized(lock){
        CashVault.checkActive(context)
        if(name.isBlank()||code.isBlank())return@synchronized null
        val saved=read()?:return@synchronized null
        if(saved.name==name.trim()&&saved.code==code.trim())saved.png else null
    }

    fun save(name:String,code:String,uri:Uri){
        CashVault.checkActive(context)
        require(name.trim().isNotBlank()&&name.length<=120&&code.trim().isNotBlank()&&code.length<=80)
        val bytes=context.contentResolver.openInputStream(uri)?.use{bounded(it,12*1024*1024)}?:error("Missing image")
        val png=sanitize(bytes)
        synchronized(lock){
            // The active account/license may change while the selected image is decoded.
            CashVault.checkActive(context)
            val stream=file.startWrite()
            try{
                val out=DataOutputStream(stream)
                out.writeInt(0x43545347);out.writeUTF(name.trim());out.writeUTF(code.trim())
                out.writeInt(png.size);out.write(png);out.flush()
                file.finishWrite(stream)
            }catch(e:Exception){file.failWrite(stream);throw e}
        }
    }

    fun clear(name:String,code:String):Unit=synchronized(lock){
        CashVault.checkActive(context)
        val saved=read()?:return@synchronized
        if(saved.name==name.trim()&&saved.code==code.trim())file.delete()
    }

    private fun read():Saved?{
        val stream=try{file.openRead()}catch(_:FileNotFoundException){return null}
        return DataInputStream(stream).use{d->
            require(d.readInt()==0x43545347)
            val name=d.readUTF();val code=d.readUTF();val length=d.readInt()
            require(name.isNotBlank()&&name.length<=120&&code.isNotBlank()&&code.length<=80&&length in 1..(8*1024*1024))
            val png=ByteArray(length);d.readFully(png);require(d.read()==-1)
            Saved(name,code,png)
        }
    }

    private fun bounded(input:InputStream,limit:Int):ByteArray{
        val output=ByteArrayOutputStream();val buf=ByteArray(8192)
        while(true){val n=input.read(buf);if(n<0)break;require(output.size()+n<=limit);output.write(buf,0,n)}
        return output.toByteArray()
    }

    private fun sanitize(source:ByteArray):ByteArray{
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeByteArray(source,0,source.size,bounds)
        require(bounds.outWidth>0&&bounds.outHeight>0)
        require(bounds.outWidth.toLong()*bounds.outHeight<=80_000_000L)
        require(bounds.outMimeType in listOf("image/jpeg","image/png","image/webp"))
        var sample=1
        while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1600)sample*=2
        val decoded=requireNotNull(BitmapFactory.decodeByteArray(source,0,source.size,BitmapFactory.Options().apply{
            inSampleSize=sample;inPreferredConfig=Bitmap.Config.ARGB_8888
        }))
        var rotated=decoded
        try{
            val orientation=runCatching{ExifInterface(ByteArrayInputStream(source)).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL)}.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            val matrix=Matrix()
            when(orientation){
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL->matrix.setScale(-1f,1f)
                ExifInterface.ORIENTATION_ROTATE_180->matrix.setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL->matrix.setScale(1f,-1f)
                ExifInterface.ORIENTATION_TRANSPOSE->{matrix.setRotate(90f);matrix.postScale(-1f,1f)}
                ExifInterface.ORIENTATION_ROTATE_90->matrix.setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE->{matrix.setRotate(-90f);matrix.postScale(-1f,1f)}
                ExifInterface.ORIENTATION_ROTATE_270->matrix.setRotate(-90f)
            }
            if(!matrix.isIdentity)rotated=Bitmap.createBitmap(decoded,0,0,decoded.width,decoded.height,matrix,true)
            val out=ByteArrayOutputStream()
            check(rotated.compress(Bitmap.CompressFormat.PNG,100,out))
            val result=out.toByteArray();require(result.size in 1..(8*1024*1024));return result
        }finally{if(rotated!==decoded)rotated.recycle();decoded.recycle()}
    }
}

