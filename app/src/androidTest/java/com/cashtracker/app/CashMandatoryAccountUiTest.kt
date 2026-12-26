package com.cashtracker.app

import android.Manifest
import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CashMandatoryAccountUiTest {
    @get:Rule val compose=createEmptyComposeRule()
    @Test fun completedAnonymousProfileCannotBypassGoogle(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName,Manifest.permission.POST_NOTIFICATIONS)
        context.getSharedPreferences("ct_welcome_v1",Context.MODE_PRIVATE).edit()
            .putBoolean("completed",true).putBoolean("started",true).putInt("step",2).commit()
        context.getSharedPreferences("ct_appcore_installation",Context.MODE_PRIVATE).edit().putBoolean("notifications",true).commit()
        context.getSharedPreferences("cashtracker_agent_profile",Context.MODE_PRIVATE).edit().putString("name","مندوب تجريبي").putString("code","100").commit()
        context.getSharedPreferences("ct_google_identity",Context.MODE_PRIVATE).edit().clear()
            .putString("email","unverified@example.invalid").commit()
        assertFalse(GoogleAccountSession.verifiedForAccess(context))
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntil(timeoutMillis=10000){compose.onAllNodesWithText("تسجيل الدخول باستخدام Google").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithText("تسجيل الدخول باستخدام Google").assertIsDisplayed()
            compose.onNodeWithText("تخطي الآن").assertDoesNotExist()
            compose.onNodeWithText("ابدأ استخدام CashTracker").assertDoesNotExist()
            compose.onNodeWithTag("home-sales-card").assertDoesNotExist()
            assertEquals("",CashOnboardingPrefs.representativeName(context))
            assertEquals("مندوب تجريبي",context.getSharedPreferences("cashtracker_agent_profile",Context.MODE_PRIVATE).getString("name",null))
            assertEquals("",CashOnboardingPrefs.representativeCode(context))
            assertEquals("100",context.getSharedPreferences("cashtracker_agent_profile",Context.MODE_PRIVATE).getString("code",null))
        }
    }
}
