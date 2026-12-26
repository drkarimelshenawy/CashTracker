package com.cashtracker.app;

/** UI transition rules only; an active lease must always come from CashLicenseRuntime. */
public final class CashLoginVerificationPolicy {
    private CashLoginVerificationPolicy(){}
    public static boolean shouldStart(String epoch,boolean eligible,String phase){
        return epoch!=null&&!epoch.isEmpty()&&eligible&&"IDLE".equals(phase);
    }
    public static boolean verified(String expected,String current,boolean activeLease){
        return activeLease&&expected!=null&&!expected.isEmpty()&&expected.equals(current);
    }
}
