package com.cashtracker.app

internal object UpdateNoticeContract {
    const val TYPE="appcore_update_v2"
    const val TOPIC="appcore_v2_cashtracker_android_updates"
    const val MAX_BUILD=2100000000L
    private val uuid=Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    fun newer(code:Long,installed:Long)=installed>0&&code in 1..MAX_BUILD&&code>installed
    fun parse(data:Map<String,String>,installed:Long):Long?{
        if(data["type"]!=TYPE||data["projectId"]!=AppCoreContract.PROJECT||
            data["platform"]!=AppCoreContract.PLATFORM||data["channel"]!=AppCoreContract.CHANNEL||
            !uuid.matches(data["appcoreNotificationId"].orEmpty()))return null
        val raw=data["versionCode"]?:return null
        if(!raw.matches(Regex("[1-9][0-9]{0,9}")))return null
        return raw.toLongOrNull()?.takeIf{newer(it,installed)}
    }
    fun matches(expected:Long,release:AppCoreContract.Release?,installed:Long,now:Long)=
        newer(expected,installed)&&release!=null&&release.versionCode==expected&&
            AppCoreContract.eligible(release,installed,now,AppCoreContract.CHANNEL)
    fun remember(seen:Set<Long>,code:Long,installed:Long):Set<Long>?{
        if(!newer(code,installed)||code in seen)return null
        return seen.filter{newer(it,installed)}.toSet()+code
    }
    fun stale(active:Long,release:AppCoreContract.Release?,installed:Long,now:Long)=
        active>0&&!matches(active,release,installed,now)
    fun canPost(enabled:Boolean,channelEnabled:Boolean)=enabled&&channelEnabled
}
