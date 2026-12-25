package com.cashtracker.app
internal data class AppNotice(val id:String,val title:String,val body:String)
internal object NotificationContract {
    fun parse(data:Map<String,String>,installed:Int):AppNotice? {
        if(data["type"]==UpdateNoticeContract.TYPE||data["projectId"]!="cashtracker"||installed<1)return null
        val id=data["appcoreNotificationId"]?:return null
        if(!id.matches(Regex("[A-Za-z0-9_-]{1,128}")))return null
        val version=data["versionCode"]?.toIntOrNull()?:return null
        if(version!=0&&version!=installed)return null
        val title=data["title"]?:return null
        val body=data["body"]?:return null
        if(title.isBlank()||title.length>80||body.isBlank()||body.length>400)return null
        return AppNotice(id,title,body)
    }
    fun remember(previous:List<String>,id:String):List<String>? {
        if(id in previous)return null
        return (previous+id).takeLast(256)
    }
}
