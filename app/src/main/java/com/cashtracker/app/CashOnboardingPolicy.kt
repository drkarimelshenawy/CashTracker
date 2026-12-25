package com.cashtracker.app

/** Pure first-launch decisions; a completed/legacy profile or existing records never get gated. */
internal object CashOnboardingPolicy {
    const val NOTIFICATIONS = 0
    const val ACCOUNT = 1
    const val REPRESENTATIVE = 2

    fun shouldShow(completed:Boolean,started:Boolean,hasRepresentative:Boolean,hasLocalData:Boolean,legacyInstall:Boolean):Boolean {
        if(completed||hasRepresentative)return false
        // Resume an explicitly started new-install wizard, including after a Drive import.
        if(started)return true
        return !hasLocalData&&!legacyInstall
    }

    fun resumeStep(saved:Int,notificationsEnabled:Boolean):Int =
        if(!notificationsEnabled)NOTIFICATIONS else saved.coerceIn(ACCOUNT,REPRESENTATIVE)

    fun canFinish(name:String,code:String,notificationsEnabled:Boolean):Boolean =
        notificationsEnabled&&name.isNotBlank()&&code.isNotBlank()
}
