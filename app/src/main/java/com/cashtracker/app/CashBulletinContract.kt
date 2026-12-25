package com.cashtracker.app

import java.time.Instant
import org.json.JSONObject

internal data class CashBulletin(val revision:Long,val active:Boolean,val title:String,val body:String,val updatedAt:Instant)
internal object CashBulletinContract {
    const val COLLECTION = "publicBulletins"
    const val APP = "cashtracker"
    const val PATH = "$COLLECTION/$APP"
    const val CACHE_TTL_MS = 6L*60*60*1000
    fun parse(raw:String):CashBulletin{
        require(raw.length<=16384)
        val fields=JSONObject(raw).getJSONObject("fields")
        require(fields.keys().asSequence().toSet()==setOf("appId","title","body","active","revision","updatedAt"))
        fun text(key:String)=fields.getJSONObject(key).getString("stringValue")
        require(text("appId")==APP)
        val title=text("title");val body=text("body")
        val revision=fields.getJSONObject("revision").getString("integerValue").toLong()
        require(revision>0&&title.isNotBlank()&&title.length<=100&&body.isNotBlank()&&body.length<=1000)
        return CashBulletin(revision,fields.getJSONObject("active").getBoolean("booleanValue"),title,body,
            Instant.parse(fields.getJSONObject("updatedAt").getString("timestampValue")))
    }
    fun accepts(value:CashBulletin,old:CashBulletin?):Boolean =
        old==null||value.revision>old.revision||value==old
    fun visible(value:CashBulletin?,dismissed:Long,receivedAt:Long,now:Long):Boolean =
        value!=null&&value.active&&value.revision>dismissed&&receivedAt>0&&now>=receivedAt&&now-receivedAt<CACHE_TTL_MS
}

