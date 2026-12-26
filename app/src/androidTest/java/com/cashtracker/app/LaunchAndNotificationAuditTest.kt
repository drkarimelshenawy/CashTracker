package com.cashtracker.app

import android.Manifest
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import java.io.File
import java.math.BigDecimal
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cashtracker.app.domain.CollectionSheet
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real UI and Android notification-manager regression, on disposable debug emulators only. */
@RunWith(AndroidJUnit4::class)
class LaunchAndNotificationAuditTest {
    @get:Rule val compose=createEmptyComposeRule()
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val c:Context get()=instrumentation.targetContext
    private val manager get()=c.getSystemService(NotificationManager::class.java)

    @Before fun resetDebugFixture(){
        check(BuildConfig.DEBUG)
        listOf("ct_welcome_v1","cashtracker_agent_profile","ct_appcore_installation","ct_google_identity",
            "ct_update_notice_v2","ct_notice_inbox","ct_update_preferences","ct_smart_storage_v1").forEach{
            c.getSharedPreferences(it,Context.MODE_PRIVATE).edit().clear().commit()
        }
        c.getSharedPreferences("ct_update_preferences",Context.MODE_PRIVATE).edit().putBoolean("check",false).commit()
        // Only disposable emulator's debug app data.
        listOf("active-draft.json","active-draft.json.bak","active-draft.json.new","collections","customers.json","ct-sync-rollback").forEach{
            java.io.File(c.filesDir,it).deleteRecursively()
        }
        manager.cancelAll()
        if(Build.VERSION.SDK_INT>=33)instrumentation.uiAutomation.grantRuntimePermission(c.packageName,Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun awaitText(text:String){
        try {
            compose.waitUntil(timeoutMillis=20000){
                compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }
        }catch(e:Throwable){throw AssertionError("Expected UI text: $text",e)}
    }
    private fun capture(name:String){
        // Screenshots are optional diagnostics, never a functional pass/fail gate.
        runCatching{
            val screenshot=instrumentation.uiAutomation.takeScreenshot()?:return@runCatching
            try{File(c.filesDir,"audit-$name.png").outputStream().use{screenshot.compress(Bitmap.CompressFormat.PNG,100,it)}}
            finally{screenshot.recycle()}
        }
    }
    private fun awaitSystem(title:String){
        compose.waitUntil(timeoutMillis=15000){
            manager.activeNotifications.any{it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()==title}
        }
    }
    @Test fun blankPreviousInstallShowsWelcomeAndCompletesThreeSteps(){
        // Reproduce the reported bug: old app state plus a blank draft, no representative.
        c.getSharedPreferences("ct_appcore_installation",Context.MODE_PRIVATE).edit().putBoolean("notifications",true).commit()
        val draft=CollectionDraft(CollectionSheet(number="",agentCode="",agentName="",date=LocalDate.now()),
            "","","","","CASH","","")
        DraftStore(c).save(draft)
        val existingCustomer=CustomerStore(c).add("عميل الاختبار")
        ActivityScenario.launch(MainActivity::class.java).use{
            awaitText("أهلًا بك في CashTracker")
            capture("welcome")
            compose.onNodeWithText("تفعيل الإشعارات والمتابعة").performClick()
            awaitText("حافظ على حسابك")
            capture("account")
            compose.onNodeWithText("تخطي الآن").performClick()
            awaitText("بيانات المندوب")
            capture("representative")
            compose.onNodeWithTag("welcome-agent-name").performTextInput("مندوب الاختبار")
            compose.onNodeWithTag("welcome-agent-name").performImeAction()
            compose.onNodeWithTag("welcome-agent-code").assertIsFocused().performTextInput("A٦٣٨")
            compose.onNodeWithTag("welcome-agent-code").performImeAction()
            compose.onNodeWithText("ابدأ استخدام CashTracker").performScrollTo().performClick()
            awaitText("مرحبًا، مندوب الاختبار")
            assertEquals("638",c.getSharedPreferences("cashtracker_agent_profile",Context.MODE_PRIVATE).getString("code",null))
            assertTrue(c.getSharedPreferences("ct_welcome_v1",Context.MODE_PRIVATE).getBoolean("completed",false))
            compose.onNodeWithText("إضافة تحصيل").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            awaitText("كشف تحصيل نقدية")
            awaitText("إضافة فاتورة وتحصيل")
            compose.onNodeWithTag("collect-customer").performScrollTo().performTextInput(existingCustomer.name)
            compose.onNodeWithTag("collect-customer").performImeAction()
            compose.onNodeWithTag("collect-invoice").assertIsFocused().performTextInput("A١٢٣")
            compose.onNodeWithTag("collect-invoice").performImeAction()
            compose.onNodeWithTag("collect-amount").assertIsFocused().performTextInput("100")
            compose.onNodeWithTag("collect-amount").performImeAction()
            compose.onNodeWithTag("collect-paid").assertIsFocused().performTextInput("50")
            compose.onNodeWithTag("collect-paid").performImeAction()
            awaitText("باقي 50")
            compose.onNodeWithText("حالة التحصيل").performScrollTo()
            assertTrue(compose.onNodeWithText("حالة التحصيل").fetchSemanticsNode().boundsInRoot.top < compose.onNodeWithText("طريقة التحصيل").fetchSemanticsNode().boundsInRoot.top)
            capture("payment-status")
            compose.onNodeWithText("صورة الفاتورة (اختياري)").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("اختيار صورة").assertExists()
            compose.onNodeWithText("تصوير").assertExists()
            capture("invoice-attachment")
            compose.onNodeWithText("إضافة للسجل").performScrollTo().performClick()
            awaitText("الفواتير المسجلة (1)")
            compose.onNodeWithText("حفظ وإنهاء").performClick()
            awaitText("الكشوف")
            val store=CollectionStore(c)
            compose.waitUntil(timeoutMillis=10000){store.ids().size==1}
            val saved=store.read(store.ids().single())
            assertEquals("638",saved.agentCode)
            assertEquals("1",saved.number)
            assertEquals(existingCustomer.id,saved.invoices.single().customer.id)
            assertEquals("123",saved.invoices.single().number)
            assertEquals(0,BigDecimal("50").compareTo(saved.remaining))
            // Exercise the actual A4 renderer on Android and check the blue company logo.
            val pdf=File(c.cacheDir,"audit-form.pdf")
            pdf.outputStream().use{CollectionSheetPdf.write(c,saved,it)}
            PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY)).use{renderer->
                assertEquals(1,renderer.pageCount)
                renderer.openPage(0).use{page->
                    assertEquals(595,page.width);assertEquals(842,page.height)
                    val bmp=Bitmap.createBitmap(page.width,page.height,Bitmap.Config.ARGB_8888)
                    try{
                        page.render(bmp,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        var blue=0
                        for(y in 40..125)for(x in 360..560){
                            val color=bmp.getPixel(x,y)
                            if(Color.blue(color)>Color.red(color)+25&&Color.blue(color)>Color.green(color)+8)blue++
                        }
                        assertTrue("Mediterraneo blue logo not rendered",blue>20)
                        File(c.filesDir,"audit-print.png").outputStream().use{bmp.compress(Bitmap.CompressFormat.PNG,100,it)}
                    }finally{bmp.recycle()}
                }
            }
            pdf.delete()
        }
    }
    @Test fun notificationAndUpdateBothReachAndroidAndInAppPopup(){
        c.getSharedPreferences("cashtracker_agent_profile",Context.MODE_PRIVATE).edit().putString("name","مندوب الاختبار").putString("code","638").commit()
        c.getSharedPreferences("ct_welcome_v1",Context.MODE_PRIVATE).edit().putBoolean("completed",true).commit()
        c.getSharedPreferences("ct_appcore_installation",Context.MODE_PRIVATE).edit().putBoolean("notifications",true).commit()
        ActivityScenario.launch(MainActivity::class.java).use{
            awaitText("مرحبًا، مندوب الاختبار")
            // Test the exact production posting path after FCM's payload gate; no real push is sent.
            instrumentation.runOnMainSync{AppCoreInstallation.postOrdinaryNotice(c,AppNotice("fixture-ordinary","رسالة اختبار محلية","محتوى تجريبي"))}
            awaitSystem("رسالة اختبار محلية")
            awaitText("رسالة اختبار محلية")
            capture("internal-notice")
            assertTrue(CashNoticeInbox.isPending(c,"fixture-ordinary"))
            // Two ordinary messages must not overwrite each other; internal-only
            // never appears in the Android notification shade.
            instrumentation.runOnMainSync{
                AppCoreInstallation.postOrdinaryNotice(c,AppNotice("fixture-internal","رسالة داخلية فقط","محتوى كامل للاختبار",NoticePresentation.INTERNAL))
            }
            assertTrue(CashNoticeInbox.isPending(c,"fixture-internal"))
            assertFalse(manager.activeNotifications.any{it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()=="رسالة داخلية فقط"})
            compose.onNodeWithText("رسالة اختبار محلية").assertIsDisplayed()
            it.recreate()
            awaitText("رسالة اختبار محلية")
            compose.onNodeWithText("تم").performClick()
            awaitText("رسالة داخلية فقط")
            assertFalse(CashNoticeInbox.isPending(c,"fixture-ordinary"))
            compose.onNodeWithText("تم").performClick()
            assertFalse(CashNoticeInbox.isPending(c,"fixture-internal"))
            instrumentation.runOnMainSync{
                AppCoreInstallation.postOrdinaryNotice(c,AppNotice("fixture-external","رسالة خارجية فقط","محتوى خارجي",NoticePresentation.EXTERNAL))
            }
            awaitSystem("رسالة خارجية فقط")
            assertFalse(CashNoticeInbox.isPending(c,"fixture-external"))
            compose.onNodeWithText("رسالة خارجية فقط").assertDoesNotExist()
            assertTrue(CashNoticeInbox.read(c).any{it.id=="fixture-ordinary"})
            
            // Verified-release fixture engages the Android and in-app paths without publishing anything.
            val next=BuildConfig.VERSION_CODE.toLong()+1
            val release=AppCoreContract.Release(2,"cashtracker","android","production","published",next,false,0,
                "https://github.com/drkarimelshenawy/CashTracker/releases/download/v-fixture/test.apk",123,"a".repeat(64),"b".repeat(64))
            val fixture=UpdateClient.Published(release,777,"fixture","محتوى تجريبي")
            instrumentation.runOnMainSync{UpdateNoticeCenter.postVerified(c,fixture,popup=true)}
            awaitSystem("تحديث جديد لـ CashTracker")
            awaitText("تحديث CashTracker متاح")
            capture("internal-update")
            assertTrue(CashNoticeInbox.read(c).any{it.id=="update_"+next&&it.update})
            compose.onNodeWithText("تم").performClick()
            assertFalse(CashNoticeInbox.isPending(c,"update_"+next))
        }
    }

    @Test fun compactAnnouncementPreviewAndDetails(){
        val title="إعلان مهم"
        val body="نسخة جديدة متاحة الآن."
        val longBody="تم تحسين تسجيل التحصيل وحفظ الكشوف وطباعة التقارير. ".repeat(12)
        ActivityScenario.launch(MainActivity::class.java).use{scenario->
            scenario.onActivity{activity->
                activity.setContent {
                    MaterialTheme(colorScheme=cashColors(false),typography=cashTypography()){
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl){
                            var bulletin by remember{mutableStateOf<CashBulletin?>(CashBulletin(1,true,title,body,java.time.Instant.now()))}
                            Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
                                Column(Modifier.fillMaxSize().safeDrawingPadding()){
                                    CompactCashHeader("مندوب الاختبار",{}, {})
                                    bulletin?.let{CashBulletinCard(it,false){bulletin=null}}
                                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                                        verticalArrangement=Arrangement.spacedBy(8.dp)){
                                        Text("مرحبًا، مندوب الاختبار",style=MaterialTheme.typography.titleLarge)
                                        Text("متابعة التحصيل والتوريد",style=MaterialTheme.typography.bodySmall)
                                        CashLedgerSummary("فاتورة التحصيل الحالية · 1",BigDecimal("1000"),BigDecimal("600"),2)
                                        CashHomeActions(onAdd={bulletin=CashBulletin(2,true,title,longBody,java.time.Instant.now())},onPrint={})
                                        Text("آخر الكشوف",style=MaterialTheme.typography.titleMedium)
                                        CashEmptyState("مفيش كشوف محفوظة بعد","سجل أول تحصيل علشان يظهر هنا.")
                                    }
                                    NavigationBar(containerColor=MaterialTheme.colorScheme.surface,tonalElevation=0.dp){
                                        listOf(Triple(4,R.drawable.ht_people,"العملاء"),Triple(1,R.drawable.nav_records,"الكشوف"),Triple(3,R.drawable.nav_home,"الرئيسية"),Triple(7,R.drawable.nav_reports,"التقارير"),Triple(5,R.drawable.nav_settings,"الإعدادات")).forEach{(id,asset,label)->
                                            NavigationBarItem(selected=id==3,onClick={},icon={Icon(painterResource(asset),null,Modifier.size(24.dp))},label={Text(label,maxLines=1,style=MaterialTheme.typography.labelSmall)})
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            compose.waitUntil(20000){compose.onAllNodesWithText(body,substring=true).fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithText("عرض التفاصيل").assertDoesNotExist()
            capture("bulletin-short")
            compose.onNodeWithContentDescription("إغلاق الإعلان").performClick()
            compose.onNodeWithText(body,substring=true).assertDoesNotExist()
            compose.onNodeWithText("إضافة تحصيل").performClick()
            compose.waitUntil(20000){compose.onAllNodesWithText(longBody.trim(),substring=true).fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithText(longBody.trim(),substring=true).performSemanticsAction(SemanticsActions.OnClick)
            compose.onNodeWithText("تم").assertExists()
            assertTrue(compose.onAllNodesWithText(longBody).fetchSemanticsNodes().isNotEmpty())
            capture("bulletin-long")
            compose.onNodeWithText("تم").performClick()
            compose.onNodeWithContentDescription("إغلاق الإعلان").performClick()
            compose.onNodeWithText(title,substring=true).assertDoesNotExist()
        }
    }

    @Test fun postUpdateNoticeWaitsForHomeAndAcknowledgesOnce(){
        val fixture=object:PostUpdateSource{
            @Volatile var pendingVersion=10L
            override fun observeInstall()=pendingVersion
            override fun pending()=pendingVersion
            override fun acknowledge(code:Long):Boolean{
                if(code!=pendingVersion)return false
                pendingVersion=0;return true
            }
            override fun cached(code:Long)=PostUpdateNotice(code,"1.0.9",true,"محتوى تحديث تجريبي",false)
            override fun fetch(code:Long):PostUpdateNotice?=null
        }
        ActivityScenario.launch(MainActivity::class.java).use{scenario->
            scenario.onActivity{activity->activity.setContent{
                MaterialTheme(colorScheme=cashColors(false)){
                    var home by remember{mutableStateOf(false)}
                    Column(Modifier.fillMaxSize().safeDrawingPadding()){
                        Text(if(home)"الرئيسية التجريبية" else "صفحة الإعداد التجريبية")
                        Button(onClick={home=!home}){Text("تبديل الصفحة")}
                        CashPostUpdatePopup(home,{},fixture)
                    }
                }
            }}
            awaitText("صفحة الإعداد التجريبية")
            compose.onNodeWithText("الجديد في هذا التحديث").assertDoesNotExist()
            compose.onNodeWithText("تبديل الصفحة").performClick()
            awaitText("الجديد في هذا التحديث")
            compose.onNodeWithText("محتوى تحديث تجريبي").assertExists()
            compose.onNodeWithText("تم").performClick()
            assertEquals(0L,fixture.pending())
            compose.onNodeWithText("تبديل الصفحة").performClick()
            compose.onNodeWithText("تبديل الصفحة").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("الجديد في هذا التحديث").assertDoesNotExist()
        }
    }

    @Test fun optionalInvoicePhotoStagesThenMovesWithoutCreatingCollection(){
        val staged=ReceiptStore(c,invoicePhotos=true,staged=true)
        val final=ReceiptStore(c,invoicePhotos=true)
        val owner=java.util.UUID.randomUUID().toString()
        val invoice=java.util.UUID.randomUUID().toString()
        val cameraDir=File(c.cacheDir,"receipt-camera").apply{mkdirs()}
        val image=File.createTempFile("fixture-", ".png", cameraDir)
        val bmp=Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888)
        try{
            bmp.eraseColor(Color.BLUE)
            image.outputStream().use{check(bmp.compress(Bitmap.CompressFormat.PNG,100,it))}
            val uri=androidx.core.content.FileProvider.getUriForFile(c,c.packageName+".receipts",image)
            val original=staged.add(owner,uri)
            val bytes=original.readBytes()
            assertTrue(CollectionStore(c).ids().isEmpty())
            assertTrue(staged.promote(owner,invoice))
            assertArrayEquals(bytes,final.list(invoice).single().readBytes())
            assertTrue(staged.list(owner).isEmpty())
            staged.undoPromote(owner,invoice)
            assertArrayEquals(bytes,staged.list(owner).single().readBytes())
            assertTrue(final.list(invoice).isEmpty())
            staged.remove(owner,staged.list(owner).single())
        }finally{bmp.recycle();image.delete()}
    }
}
