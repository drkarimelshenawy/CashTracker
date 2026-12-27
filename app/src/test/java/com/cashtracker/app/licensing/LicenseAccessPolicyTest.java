package com.cashtracker.app.licensing;
import static com.cashtracker.app.licensing.LicenseAccessPolicy.*;
public final class LicenseAccessPolicyTest {
 private static int n;
 @org.junit.Test public void localPolicyChecks(){main(new String[0]);}
 private static void check(boolean value){if(!value)throw new AssertionError("case "+n);n++;}
 public static void main(String[] args){
  n=0;
  check(decide(true,LeaseGate.Status.ACTIVE,Remote.UNAVAILABLE)==Decision.ALLOW);
  check(decide(true,LeaseGate.Status.EXPIRED,Remote.UNAVAILABLE)==Decision.EXPIRED);
  check(decide(true,LeaseGate.Status.RECHECK_REQUIRED,Remote.ACTIVE)==Decision.NEED_LICENSE);
  check(decide(false,LeaseGate.Status.ACTIVE,Remote.ACTIVE)==Decision.NEED_LICENSE);
  check(decide(true,LeaseGate.Status.ACTIVE,Remote.AUTHORITATIVE_DENIED)==Decision.REVOKED);
  for(String code:new String[]{"revoked","suspended","expired","license_not_found","device_retired","device_reset_pending","account_mismatch","update_required"})check(authoritativeDenial(403,code));
  for(String code:new String[]{"challenge_invalid","device_untrusted","wrong_application","invalid_code","unknown","verification_unavailable"})check(!authoritativeDenial(403,code));
  check(!authoritativeDenial(503,"revoked"));check(!authoritativeDenial(429,"revoked"));check(!authoritativeDenial(200,"revoked"));
  check(shouldRequestAutomaticTrial("activate","",null,13));
  check(!shouldRequestAutomaticTrial("activate","",null,12));
  check(!shouldRequestAutomaticTrial("activate","manual-code",null,13));
  check(!shouldRequestAutomaticTrial("activate","","prior-license",13));
  check(!shouldRequestAutomaticTrial("renew","","prior-license",13));
  check(!authoritativeDenial(403,"trial_disabled"));
  check(!authoritativeDenial(403,"trial_already_used"));
  System.out.println("PASS "+n+" local access policy checks");
 }
}
