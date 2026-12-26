package com.cashtracker.app

/** Setup completion is based on the user's actual required representative data.
 * A blank draft, restored preferences, an install-time change or a prior login
 * are not proof that the user finished onboarding. */
internal object CashOnboardingPolicy {
    const val NOTIFICATIONS = 0
    const val ACCOUNT = 1
    const val REPRESENTATIVE = 2

    fun shouldShow(completed:Boolean,started:Boolean,name:String,code:String,notificationsEnabled:Boolean,verifiedGoogle:Boolean):Boolean {
        val profileComplete=name.isNotBlank()&&isInvoiceDigits(code)
        // A fully configured legacy user with working notifications is not
        // forced through setup again. Older users who never activated
        // notifications are guided once, with their profile preserved.
        // Android revocation after completed setup never deletes or resets work.
        return !verifiedGoogle || !profileComplete || (!completed && (started || !notificationsEnabled))
    }

    fun resumeStep(saved:Int,notificationsEnabled:Boolean,verifiedGoogle:Boolean):Int = when {
        !notificationsEnabled -> NOTIFICATIONS
        !verifiedGoogle && saved>=ACCOUNT -> ACCOUNT
        else -> saved.coerceIn(NOTIFICATIONS,REPRESENTATIVE)
    }

    fun canFinish(name:String,code:String,notificationsEnabled:Boolean,verifiedGoogle:Boolean):Boolean =
        notificationsEnabled&&verifiedGoogle&&name.isNotBlank()&&isInvoiceDigits(code)
}
