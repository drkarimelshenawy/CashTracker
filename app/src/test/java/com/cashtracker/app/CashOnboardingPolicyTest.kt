package com.cashtracker.app

import org.junit.Assert.*
import org.junit.Test

class CashOnboardingPolicyTest {
    @Test fun freshInstallAndBlankUpgradeMustSeeWelcome(){
        assertTrue(CashOnboardingPolicy.shouldShow(false,false,"","",false,true))
        // A prior blank draft/install time/identity can no longer affect the gate.
        assertTrue(CashOnboardingPolicy.shouldShow(false,false," "," ",true,true))
        assertTrue(CashOnboardingPolicy.shouldShow(true,false,"","",true,true))
        assertTrue(CashOnboardingPolicy.shouldShow(false,false,"المندوب","",true,true))
        assertTrue(CashOnboardingPolicy.shouldShow(false,false,"","638",true,true))
    }
    @Test fun preserveCompleteLegacyProfileAndResumeInterruptedWizard(){
        assertFalse(CashOnboardingPolicy.shouldShow(false,false,"المندوب","638",true,true))
        assertTrue(CashOnboardingPolicy.shouldShow(false,true,"المندوب","638",true,true))
        assertTrue(CashOnboardingPolicy.shouldShow(false,true,"","",false,true))
        assertFalse(CashOnboardingPolicy.shouldShow(true,true,"المندوب","638",true,true))
        assertTrue(CashOnboardingPolicy.shouldShow(false,false,"المندوب","638",false,true))
        assertFalse(CashOnboardingPolicy.shouldShow(true,true,"المندوب","638",false,true))
    }
    @Test fun mandatoryGoogleEvenForLegacyCompletedAndIntermediateState(){
        assertTrue(CashOnboardingPolicy.shouldShow(true,true,"المندوب","638",true,false))
        assertTrue(CashOnboardingPolicy.shouldShow(false,false,"المندوب","638",true,false))
        assertEquals(CashOnboardingPolicy.ACCOUNT,CashOnboardingPolicy.resumeStep(2,true,false))
        assertFalse(CashOnboardingPolicy.canFinish("المندوب","638",true,false))
        assertTrue(CashOnboardingPolicy.canFinish("المندوب","638",true,true))
    }
    @Test fun permissionCannotBeSkippedAndAlreadyGrantedStillShowsWelcome(){
        for(saved in 0..3)assertEquals(CashOnboardingPolicy.NOTIFICATIONS,CashOnboardingPolicy.resumeStep(saved,false,true))
        assertEquals(CashOnboardingPolicy.NOTIFICATIONS,CashOnboardingPolicy.resumeStep(0,true,true))
        assertEquals(CashOnboardingPolicy.ACCOUNT,CashOnboardingPolicy.resumeStep(1,true,true))
        assertEquals(CashOnboardingPolicy.REPRESENTATIVE,CashOnboardingPolicy.resumeStep(2,true,true))
        assertFalse(CashOnboardingPolicy.canFinish("المندوب","1",false,true))
        assertFalse(CashOnboardingPolicy.canFinish(" ","1",true,true))
        assertFalse(CashOnboardingPolicy.canFinish("المندوب"," ",true,true))
        assertTrue(CashOnboardingPolicy.canFinish("المندوب","1",true,true))
        assertFalse(CashOnboardingPolicy.canFinish("المندوب","abc",true,true))
        assertFalse(CashOnboardingPolicy.canFinish("المندوب","6x38",true,true))
        assertTrue(CashOnboardingPolicy.canFinish("المندوب","٠٦٣٨",true,true))
        assertEquals("0638",invoiceDigits("x٠٦٣٨!"))
    }
}
