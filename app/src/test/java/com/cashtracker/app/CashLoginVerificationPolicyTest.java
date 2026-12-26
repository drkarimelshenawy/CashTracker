package com.cashtracker.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class CashLoginVerificationPolicyTest {
    @Test public void onceForEligibleSession(){
        assertTrue(CashLoginVerificationPolicy.shouldStart("session",true,"IDLE"));
        for(String phase:new String[]{"CHECKING","VERIFIED","ALLOWED","BLOCKED"})assertFalse(CashLoginVerificationPolicy.shouldStart("session",true,phase));
        assertFalse(CashLoginVerificationPolicy.shouldStart(null,true,"IDLE"));
        assertFalse(CashLoginVerificationPolicy.shouldStart("session",false,"IDLE"));
    }
    @Test public void noSuccessWithoutSameSessionAndActiveLease(){
        assertTrue(CashLoginVerificationPolicy.verified("a","a",true));
        assertFalse(CashLoginVerificationPolicy.verified("a","a",false));
        assertFalse(CashLoginVerificationPolicy.verified("a","b",true));
        assertFalse(CashLoginVerificationPolicy.verified("a",null,true));
        assertFalse(CashLoginVerificationPolicy.verified(null,null,true));
    }
}
