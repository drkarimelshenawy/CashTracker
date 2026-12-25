package com.cashtracker.app

import org.junit.Assert.*
import org.junit.Test

class CashOnboardingPolicyTest {
    @Test fun onlyNewInstallStartsWelcome(){
        assertTrue(CashOnboardingPolicy.shouldShow(false,false,false,false,false))
        assertFalse(CashOnboardingPolicy.shouldShow(false,false,true,false,false))
        assertFalse(CashOnboardingPolicy.shouldShow(false,false,false,true,false))
        assertFalse(CashOnboardingPolicy.shouldShow(false,false,false,false,true))
        assertFalse(CashOnboardingPolicy.shouldShow(true,false,false,false,false))
    }
    @Test fun incompleteNewSetupResumesButSavedProfileBypasses(){
        assertTrue(CashOnboardingPolicy.shouldShow(false,true,false,true,true))
        assertFalse(CashOnboardingPolicy.shouldShow(false,true,true,true,true))
        assertFalse(CashOnboardingPolicy.shouldShow(true,true,false,false,false))
    }
    @Test fun permissionCannotBeSkippedOrRevokedBeforeFinish(){
        for(saved in 0..3)assertEquals(CashOnboardingPolicy.NOTIFICATIONS,CashOnboardingPolicy.resumeStep(saved,false))
        assertEquals(CashOnboardingPolicy.ACCOUNT,CashOnboardingPolicy.resumeStep(CashOnboardingPolicy.ACCOUNT,true))
        assertEquals(CashOnboardingPolicy.REPRESENTATIVE,CashOnboardingPolicy.resumeStep(CashOnboardingPolicy.REPRESENTATIVE,true))
        assertFalse(CashOnboardingPolicy.canFinish("المندوب","1",false))
        assertFalse(CashOnboardingPolicy.canFinish(" ","1",true))
        assertFalse(CashOnboardingPolicy.canFinish("المندوب"," ",true))
        assertTrue(CashOnboardingPolicy.canFinish("المندوب","1",true))
    }
}
