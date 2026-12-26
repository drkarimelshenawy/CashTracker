package com.cashtracker.app.licensing;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.cashtracker.app.licensing.LicenseStatusContract.Outcome.*;

public final class LicenseStatusContractTest {
    static final long NOW=1800000000000L,EXPIRES=NOW+60000L;
    static final String NONCE="N".repeat(32);
    static LeaseGate.StatusSnapshot snapshot(){
        LeaseGate.Claims c=new LeaseGate.Claims(1,"cashtracker","uid","a".repeat(64),"L".repeat(32),"C".repeat(32),"trial",10,NOW,EXPIRES,EXPIRES,1);
        return new LeaseGate.StatusSnapshot("sample.lease.token",c,NOW);
    }
    @Test public void confirmedStateMustCorrelateExactly(){
        var s=snapshot();
        assertEquals(ACTIVE,LicenseStatusContract.validate(s,NONCE,true,"active",NONCE,NOW,EXPIRES));
        assertEquals(REVOKED,LicenseStatusContract.validate(s,NONCE,true,"revoked",NONCE,NOW,EXPIRES));
        assertEquals(SUSPENDED,LicenseStatusContract.validate(s,NONCE,true,"suspended",NONCE,NOW,EXPIRES));
        assertEquals(UNKNOWN,LicenseStatusContract.validate(s,NONCE,true,"revoked","x".repeat(32),NOW,EXPIRES));
        assertEquals(UNKNOWN,LicenseStatusContract.validate(s,NONCE,false,"revoked",NONCE,NOW,EXPIRES));
        assertEquals(UNKNOWN,LicenseStatusContract.validate(s,NONCE,"true","revoked",NONCE,NOW,EXPIRES));
        assertEquals(UNKNOWN,LicenseStatusContract.validate(s,NONCE,true,"active",NONCE,NOW,EXPIRES+60000));
        assertEquals(UNKNOWN,LicenseStatusContract.validate(s,NONCE,true,"revoked",NONCE,NOW+120001,EXPIRES));
        assertEquals(UNKNOWN,LicenseStatusContract.validate(s,NONCE,true,"revoked",NONCE,NOW,(double)EXPIRES));
        assertEquals(UNKNOWN,LicenseStatusContract.validate(s,NONCE,true,"nonsense",NONCE,NOW,EXPIRES));
        assertFalse(ACTIVE.confirmedDenial());assertFalse(UNKNOWN.confirmedDenial());
        for(var result:new LicenseStatusContract.Outcome[]{REVOKED,SUSPENDED,EXPIRED,ACTIVATION_EXPIRED,ACCOUNT_CHANGED,DEVICE_RETIRED,UPDATE_REQUIRED,RENEWAL_REQUIRED})assertTrue(result.confirmedDenial());
    }
    @Test public void nonceUsesFull192BitsAndChallengeIsBound()throws Exception{
        String a=LicenseStatusContract.newNonce(),b=LicenseStatusContract.newNonce();assertEquals(32,a.length());assertEquals(24,java.util.Base64.getUrlDecoder().decode(a).length);assertNotEquals(a,b);
        String challenge=LicenseStatusContract.challenge(snapshot(),NONCE);
        assertEquals("appcore-licensing-status-v1:cashtracker:uid:"+"L".repeat(32)+":"+"a70c773e22bf8ae96250f7e64e46b79e3a94196cc5f520f8b0d44025767e5406"+":"+NONCE+":"+NOW,challenge);
    }
}
