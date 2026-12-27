package com.cashtracker.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

class InvoicePhotoEditorUiTest {
    @get:Rule val compose=createComposeRule()

    @Test fun previewBeforeConfirmationAndCancelDoesNotSave(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"photo-ui-"+UUID.randomUUID()).apply{mkdirs()}
        val context=licensedStorageFixture(base,root)
        val source=File(root,"fixture.png")
        val b=Bitmap.createBitmap(160,240,Bitmap.Config.ARGB_8888);b.eraseColor(Color.BLUE)
        source.outputStream().use{assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,it))};b.recycle()
        val original=source.readBytes()
        var saved=0;var closed=0
        try{
            compose.setContent{
                MaterialTheme{
                    CompositionLocalProvider(LocalCashVault provides context,LocalLayoutDirection provides LayoutDirection.Rtl){
                        InvoicePhotoEditor(source,false,onDismiss={closed++},onSave={saved++})
                    }
                }
            }
            compose.waitUntil(10000){compose.onAllNodesWithText("تطبيق القص").fetchSemanticsNodes().isNotEmpty() &&
                runCatching{compose.onNodeWithText("تطبيق القص").assertIsEnabled();true}.getOrDefault(false)}
            compose.onNodeWithText("قص منظور").performClick()
            compose.onNodeWithText("تدوير 90°").performClick()
            compose.onNodeWithText("تطبيق القص").performClick()
            compose.waitUntil(10000){compose.onAllNodesWithText("اعتماد الصورة").fetchSemanticsNodes().isNotEmpty()}
            compose.runOnIdle{assertEquals(0,saved);assertArrayEquals(original,source.readBytes())}
            compose.onNodeWithText("تعديل الحدود").performClick()
            compose.onNodeWithText("إلغاء").performClick()
            compose.runOnIdle{assertEquals(1,closed);assertEquals(0,saved)}
        }finally{root.deleteRecursively()}
    }
}
