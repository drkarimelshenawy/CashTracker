package com.cashtracker.app.licensing;

/** Local operation admission. Only an authenticated, bound authoritative reply can invalidate
 * a signed offline lease; temporary communication failures never extend it or revoke it. */
public final class LicenseAccessPolicy {
    public enum Remote { ACTIVE, AUTHORITATIVE_DENIED, UNAVAILABLE }
    public enum Decision { ALLOW, NEED_LICENSE, EXPIRED, REVOKED }
    private LicenseAccessPolicy(){}
    public static boolean authoritativeDenial(int httpStatus,String code){
        if(httpStatus!=403||code==null)return false;
        switch(code){
            case "revoked": case "suspended": case "expired": case "license_not_found":
            case "device_retired": case "device_reset_pending": case "account_mismatch":
            case "update_required": case "account_drain_pending": return true;
            default:return false;
        }
    }
    /** Only an unbound, code-free activation on the new client may request a free trial. */
    public static boolean shouldRequestAutomaticTrial(String action,String code,String licenseId,long version){
        return "activate".equals(action)&&(code==null||code.isEmpty())&&licenseId==null&&version>=13;
    }
    public static Decision decide(boolean identityCurrent,LeaseGate.Status local,Remote remote){
        if(!identityCurrent)return Decision.NEED_LICENSE;
        if(remote==Remote.AUTHORITATIVE_DENIED)return Decision.REVOKED;
        if(local==LeaseGate.Status.EXPIRED)return Decision.EXPIRED;
        if(local!=LeaseGate.Status.ACTIVE)return Decision.NEED_LICENSE;
        return Decision.ALLOW;
    }
}
