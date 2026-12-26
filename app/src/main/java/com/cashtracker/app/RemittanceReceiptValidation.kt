package com.cashtracker.app

import com.cashtracker.app.domain.CollectionSheet
import java.io.File

/** Company remittances are created with exactly one verified image. Preserve that relationship across restores. */
internal object RemittanceReceiptValidation {
    fun validate(root:File,sheets:List<CollectionSheet>){
        val ids=sheets.flatMap{it.remittances}.map{it.id}
        require(ids.distinct().size==ids.size)
        ids.forEach{id->
            val dir=File(root,"receipts/$id")
            val images=dir.listFiles().orEmpty().filter{it.isFile&&!it.name.endsWith(".tmp")}
            require(images.size==1)
            val file=images.single()
            require(file.extension in setOf("jpg","png","webp")&&file.length() in 1L..25L*1024*1024)
            require(CashSyncArchive.digest(file)==file.nameWithoutExtension)
            val o=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
            android.graphics.BitmapFactory.decodeFile(file.path,o)
            require(o.outWidth>0&&o.outHeight>0&&o.outMimeType in setOf("image/jpeg","image/png","image/webp"))
        }
    }
}
