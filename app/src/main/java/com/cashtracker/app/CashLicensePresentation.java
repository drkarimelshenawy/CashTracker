package com.cashtracker.app;

/** UI-only wording. Never decides whether a lease permits business access. */
public final class CashLicensePresentation {
    private CashLicensePresentation() {}
    public static final String SUPPORT_EMAIL = "AppCore.web@gmail.com";
    public static final String SUPPORT_SUBJECT = "طلب تفعيل ترخيص CashTracker";

    public static final class View {
        public final String badge, detail, action;
        public final boolean warning;
        View(String badge,String detail,String action,boolean warning){
            this.badge=badge;this.detail=detail;this.action=action;this.warning=warning;
        }
    }
    public static View status(String outcome){
        if(outcome==null)outcome="UNKNOWN";
        switch(outcome){
            case "REVOKED":
                return new View("تم إلغاء الترخيص","تواصل مع الدعم للحصول على ترخيص جديد.","تفعيل الترخيص",true);
            case "SUSPENDED":
                return new View("الترخيص موقوف مؤقتًا","راجع الدعم ثم حاول تأكيد الترخيص مرة أخرى.","تأكيد الترخيص",true);
            case "EXPIRED":
            case "RENEWAL_REQUIRED":
                return new View("انتهت صلاحية الترخيص","جدّد ترخيصك لاستكمال استخدام التطبيق.","تجديد الترخيص",true);
            case "ACTIVATION_EXPIRED":
                return new View("انتهت مهلة التفعيل","اطلب ترخيصًا جديدًا من الدعم.","تفعيل الترخيص",true);
            case "ACCOUNT_CHANGED":
            case "DEVICE_RETIRED":
                return new View("الترخيص غير مرتبط","راجع الحساب أو اطلب مراجعة ارتباط الجهاز.","تفعيل الترخيص",true);
            case "UPDATE_REQUIRED":
                return new View("يلزم تحديث التطبيق","حدّث التطبيق للمتابعة أو تواصل مع الدعم.","تأكيد الترخيص",true);
            case "ACTIVE":
                // A status response alone cannot grant access; a signed lease is still required.
                return new View("يلزم تأكيد الترخيص","اتصل بالإنترنت وأكّد الترخيص للوصول إلى التطبيق.","تأكيد الترخيص",false);
            default:
                return new View("الترخيص غير مفعّل","فعّل ترخيصك للوصول إلى وظائف التطبيق.","تفعيل الترخيص",false);
        }
    }
    /** Only include information the user can review in the mail draft. No license code,
     * tokens, device identifier, customer data, or payment data. */
    public static String supportBody(String email,String version){
        return "مرحبًا، أريد طلب تفعيل ترخيص CashTracker.\n"
            +"حساب Google: "+safe(email,254)+"\n"
            +"إصدار التطبيق: "+safe(version,32)+"\n"
            +"شكرًا.";
    }
    private static String safe(String value,int max){
        if(value==null||value.trim().isEmpty())return "غير متاح";
        String clean=value.replaceAll("[\\r\\n\\p{Cntrl}]"," ").trim();
        return clean.substring(0,Math.min(clean.length(),max));
    }
}
