package com.cashtracker.app

import org.junit.Assert.*
import org.junit.Test

class CashOnboardingPolicyTest {
    @Test fun freshInstallAndBlankUpgradeMustSeeWelcome(){
        assertTrue(CashOnboardingPolicy.shouldShow(false,false,"","",false))
        // A prior blank draft/install time/identity can no longer affect the gate.
        assertTrue(CashOnboardingPolicy.shouldShow(false,false," "," ",true))
        assertTrue(CashOnboardingPolicy.shouldShow(true,false,"","",true))
        assertTrue(CashOnboardingPolicy.shouldShow(false,false,"المندوب","",true))
        assertTrue(CashOnboardingPolicy.shouldShow(false,false,"","638",true))
    }
    @Test fun preserveCompleteLegacyProfileAndResumeInterruptedWizard(){
        assertFalse(CashOnboardingPolicy.shouldShow(false,false,"المندوب","638",true))
        assertTrue(CashOnboardingPolicy.shouldShow(false,true,"المندوب","638",true))
        assertTrue(CashOnboardingPolicy.shouldShow(false,true,"","",false))
        assertFalse(CashOnboardingPolicy.shouldShow(true,true,"المندوب","638",true))
        assertTrue(CashOnboardingPolicy.shouldShow(false,false,"المندوب","638",false))
        assertFalse(CashOnboardingPolicy.shouldShow(true,true,"المندوب","638",false))
    }
    @Test fun permissionCannotBeSkippedAndAlreadyGrantedStillShowsWelcome(){
        for(saved in 0..3)assertEquals(CashOnboardingPolicy.NOTIFICATIONS,CashOnboardingPolicy.resumeStep(saved,false))
        assertEquals(CashOnboardingPolicy.NOTIFICATIONS,CashOnboardingPolicy.resumeStep(0,true))
        assertEquals(CashOnboardingPolicy.ACCOUNT,CashOnboardingPolicy.resumeStep(1,true))
        assertEquals(CashOnboardingPolicy.REPRESENTATIVE,CashOnboardingPolicy.resumeStep(2,true))
        assertFalse(CashOnboardingPolicy.canFinish("المندوب","1",false))
        assertFalse(CashOnboardingPolicy.canFinish(" ","1",true))
        assertFalse(CashOnboardingPolicy.canFinish("المندوب"," ",true))
        assertTrue(CashOnboardingPolicy.canFinish("المندوب","1",true))
        assertFalse(CashOnboardingPolicy.canFinish("المندوب","abc",true))
        assertFalse(CashOnboardingPolicy.canFinish("المندوب","6x38",true))
        assertTrue(CashOnboardingPolicy.canFinish("المندوب","٠٦٣٨",true))
        assertEquals("0638",invoiceDigits("x٠٦٣٨!"))
    }
}
