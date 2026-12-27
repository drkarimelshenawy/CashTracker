package com.cashtracker.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import com.cashtracker.app.domain.CollectionSheet
import java.io.File
import java.io.OutputStream
import kotlin.math.roundToInt

/** Render the exact same PDF, not a separately laid-out image or screen capture. */
internal object CollectionImageExport {
    const val DPI=300
    data class Prepared(val pdf:File,val pages:Int,val baseName:String,private val validate:()->Unit){
        fun dispose(){pdf.delete()}
        fun checkAllowed(){validate();check(pdf.isFile)}
    }
    private fun stillAllowed(context:Context,sheet:CollectionSheet){
        CashVault.checkActive(context)
        require(PermanentDeletion.read(context.filesDir).filter(sheet)==sheet){"Collection has been deleted or changed"}
    }
    fun prepare(context:Context,sheet:CollectionSheet,receipts:List<Pair<String,File>>,remittanceReceipts:List<Pair<String,File>>,options:CollectionOutputOptions):Prepared=
        prepareDocument(context,CashPdfExportPolicy.fileName(sheet.number,sheet.date.toString()).removeSuffix(".pdf"),{
            stillAllowed(context,sheet)
            CollectionSheetPdf.checkManualAttachments(context,sheet,options)
        }){CollectionSheetPdf.write(context,sheet,it,receipts,remittanceReceipts,options)}

    fun prepareSales(context:Context,report:DailySalesReport,signaturePng:ByteArray?):Prepared=
        prepareDocument(context,"CashTracker-Sales-${report.date}",{CashVault.checkActive(context)}){
            DailySalesPdf.write(context,report,it,signaturePng)
        }

    private fun prepareDocument(context:Context,baseName:String,validate:()->Unit,write:(OutputStream)->Unit):Prepared=synchronized(CashDataLock.lock){
        validate()
        val file=File.createTempFile("document-image-", ".pdf",context.cacheDir)
        try{
            file.outputStream().use(write)
            val pages=ReceiptPreview.pageCount(file);require(pages>0)
            validate()
            Prepared(file,pages,baseName,validate)
        }catch(e:Exception){file.delete();throw e}
    }
    /** 300-DPI A4 PNG, rendered one page at a time to keep memory bounded. */
    fun writePage(pdf:File,index:Int,output:OutputStream,dpi:Int=DPI){
        require(dpi in 72..300)
        val fd=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer=try{PdfRenderer(fd)}catch(e:Exception){fd.close();throw e}
        renderer.use{
            it.openPage(index).use{page->renderPage(page,output,dpi)}
        }
    }
    private fun renderPage(page:PdfRenderer.Page,output:OutputStream,dpi:Int){
        val width=(page.width*dpi/72f).roundToInt().coerceAtLeast(1)
        val height=(page.height*dpi/72f).roundToInt().coerceAtLeast(1)
        val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        try{
            bitmap.eraseColor(Color.WHITE)
            val matrix=Matrix().apply{setScale(width.toFloat()/page.width,height.toFloat()/page.height)}
            page.render(bitmap,null,matrix,PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            check(bitmap.compress(Bitmap.CompressFormat.PNG,100,output))
        }finally{bitmap.recycle()}
    }
    fun saveSingle(context:Context,request:Prepared,uri:Uri)=synchronized(CashDataLock.lock){
        require(request.pages==1);CashVault.checkActive(context);request.checkAllowed()
        requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use{writePage(request.pdf,0,it)}
    }
    /** One chosen directory; all pages saved as individual numbered PNGs.
     * On failure only documents created by this request are rolled back. */
    fun saveAll(context:Context,request:Prepared,tree:Uri):Int=synchronized(CashDataLock.lock){
        CashVault.checkActive(context);request.checkAllowed()
        require(DocumentsContract.isTreeUri(tree))
        val resolver=context.contentResolver
        val directory=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
        val created=mutableListOf<Uri>()
        try{
            val fd=ParcelFileDescriptor.open(request.pdf,ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer=try{PdfRenderer(fd)}catch(e:Exception){fd.close();throw e}
            renderer.use{
                check(it.pageCount==request.pages)
                repeat(request.pages){i->
                    val name=request.baseName+"-"+(i+1).toString().padStart(2,'0')+".png"
                    val target=requireNotNull(DocumentsContract.createDocument(resolver,directory,"image/png",name))
                    created.add(target)
                    it.openPage(i).use{page->requireNotNull(resolver.openOutputStream(target,"wt")).use{output->renderPage(page,output,DPI)}}
                }
            }
            created.size
        }catch(e:Exception){
            created.forEach{u->runCatching{DocumentsContract.deleteDocument(resolver,u)}}
            throw e
        }
    }
}
