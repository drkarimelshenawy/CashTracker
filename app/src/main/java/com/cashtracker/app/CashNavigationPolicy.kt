package com.cashtracker.app

/** Keep visible and Android-system back navigation on exactly the same route. */
internal object CashNavigationPolicy {
    private val mainTabs=setOf(1,3,4,5,7)
    private val settingsChildren=setOf(2,6,8,9,10,11,12)
    fun editorOrigin(section:Int)=if(section in mainTabs)section else 3
    fun backSection(section:Int,customerHistory:Boolean,editorFrom:Int):Int=when {
        section==4&&customerHistory -> 4
        section==0 -> editorOrigin(editorFrom)
        section in settingsChildren -> 5
        else -> 3
    }
    fun isSubpage(section:Int,customerHistory:Boolean)=section==0||section==13||section in settingsChildren||(section==4&&customerHistory)
}
