package com.cashtracker.app.licensing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/** Pure protocol contract matching AppCore b40d7d1. An active status NEVER extends a lease. */
public final class LicenseStatusContract {
    private LicenseStatusContract(){}
    public enum Outcome { ACTIVE, REVOKED, SUSPENDED, EXPIRED, ACTIVATION_EXPIRED, ACCOUNT_CHANGED,
        DEVICE_RETIRED, UPDATE_REQUIRED, RENEWAL_REQUIRED, UNKNOWN;
        public boolean confirmedDenial(){return this!=ACTIVE&&this!=UNKNOWN;}
    }
    public static String newNonce(){byte[] b=new byte[24];new SecureRandom().nextBytes(b);return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    public static String challenge(LeaseGate.StatusSnapshot snapshot,String nonce)throws Exception{
        if(snapshot==null||nonce==null||!nonce.matches("[A-Za-z0-9_-]{32}"))throw new IllegalArgumentException("invalid nonce");
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(snapshot.token.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex=new StringBuilder(64);for(byte b:digest)hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        return "appcore-licensing-status-v1:"+snapshot.app+":"+snapshot.uid+":"+snapshot.licenseId+":"+hex+":"+nonce+":"+snapshot.timestamp;
    }
    private static boolean integral(Object v){return v instanceof Integer || v instanceof Long;}
    public static Outcome validate(LeaseGate.StatusSnapshot snapshot,String expectedNonce,Object confirmed,Object status,Object nonce,Object serverTime,Object expiresAt){
        if(snapshot==null||expectedNonce==null||!expectedNonce.equals(nonce)||!Boolean.TRUE.equals(confirmed)||!(status instanceof String)||!integral(serverTime)||!integral(expiresAt))return Outcome.UNKNOWN;
        long now=((Number)serverTime).longValue(),expires=((Number)expiresAt).longValue();
        if(expires!=snapshot.expiresAt||now<=0||snapshot.timestamp<=0||Math.abs(now-snapshot.timestamp)>120000L)return Outcome.UNKNOWN;
        switch((String)status){
            case "active": return Outcome.ACTIVE;
            case "revoked": return Outcome.REVOKED;
            case "suspended": return Outcome.SUSPENDED;
            case "expired":return Outcome.EXPIRED;
            case "activation_expired":return Outcome.ACTIVATION_EXPIRED;
            case "account_changed":return Outcome.ACCOUNT_CHANGED;
            case "device_retired":return Outcome.DEVICE_RETIRED;
            case "update_required":return Outcome.UPDATE_REQUIRED;
            case "renewal_required":return Outcome.RENEWAL_REQUIRED;
            default:return Outcome.UNKNOWN;
        }
    }
}
