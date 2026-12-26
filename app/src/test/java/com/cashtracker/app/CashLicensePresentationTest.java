package com.cashtracker.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class CashLicensePresentationTest {
    @Test public void statusLabelsDistinguishDenials() {
        assertFalse(CashLicensePresentation.status("UNKNOWN").warning);
        for(String state:new String[]{"REVOKED","SUSPENDED","EXPIRED","ACTIVATION_EXPIRED","ACCOUNT_CHANGED","DEVICE_RETIRED","UPDATE_REQUIRED","RENEWAL_REQUIRED"})
            assertTrue(state,CashLicensePresentation.status(state).warning);
        assertNotEquals(CashLicensePresentation.status("REVOKED").badge,CashLicensePresentation.status("SUSPENDED").badge);
        assertEquals("تجديد الترخيص",CashLicensePresentation.status("EXPIRED").action);
        assertEquals("تجديد الترخيص",CashLicensePresentation.status("RENEWAL_REQUIRED").action);
        assertEquals("تأكيد الترخيص",CashLicensePresentation.status("ACTIVE").action);
    }
    @Test public void supportDraftContainsOnlyAccountAndVersion(){
        String body=CashLicensePresentation.supportBody("sales@example.com","1.0.10");
        assertEquals("مرحبًا، أريد طلب تفعيل ترخيص CashTracker.\nحساب Google: sales@example.com\nإصدار التطبيق: 1.0.10\nشكرًا.",body);
        assertEquals("AppCore.web@gmail.com",CashLicensePresentation.SUPPORT_EMAIL);
        assertTrue(CashLicensePresentation.supportBody(null,null).contains("غير متاح"));
        assertFalse(CashLicensePresentation.supportBody("foo\nbar","1").contains("foo\nbar"));
    }
}
