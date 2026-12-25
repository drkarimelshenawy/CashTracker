package com.cashtracker.app

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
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
        compose.waitUntil(timeoutMillis=20000){
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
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
        ActivityScenario.launch(MainActivity::class.java).use{
            awaitText("أهلًا بك في CashTracker")
            compose.onNodeWithText("تفعيل الإشعارات والمتابعة").performClick()
            awaitText("حافظ على حسابك")
            compose.onNodeWithText("تخطي الآن").performClick()
            awaitText("بيانات المندوب")
            compose.onNodeWithTag("welcome-agent-name").performTextInput("مندوب الاختبار")
            compose.onNodeWithTag("welcome-agent-code").performTextInput("638")
            compose.onNodeWithText("ابدأ استخدام CashTracker").performScrollTo().performClick()
            awaitText("مرحبًا، مندوب الاختبار")
            assertEquals("638",c.getSharedPreferences("cashtracker_agent_profile",Context.MODE_PRIVATE).getString("code",null))
            assertTrue(c.getSharedPreferences("ct_welcome_v1",Context.MODE_PRIVATE).getBoolean("completed",false))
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
            compose.onNodeWithText("عرض الإشعارات").performClick()
            awaitText("الإشعارات")
            assertTrue(CashNoticeInbox.read(c).any{it.id=="fixture-ordinary"})
            compose.onNodeWithContentDescription("رجوع").performClick()
            awaitText("الإعدادات")

            // Verified-release fixture engages the Android and in-app paths without publishing anything.
            val next=BuildConfig.VERSION_CODE.toLong()+1
            val release=AppCoreContract.Release(2,"cashtracker","android","production","published",next,false,0,
                "https://github.com/drkarimelshenawy/CashTracker/releases/download/v-fixture/test.apk",123,"a".repeat(64),"b".repeat(64))
            val fixture=UpdateClient.Published(release,777,"fixture","محتوى تجريبي")
            instrumentation.runOnMainSync{UpdateNoticeCenter.postVerified(c,fixture,popup=true)}
            awaitSystem("تحديث جديد لـ CashTracker")
            awaitText("تحديث CashTracker متاح")
            assertTrue(CashNoticeInbox.read(c).any{it.id=="update_"+next&&it.update})
        }
    }
}
