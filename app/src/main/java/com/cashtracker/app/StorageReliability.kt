package com.cashtracker.app

import org.json.JSONObject
import java.io.IOException

internal enum class DriveFailureKind { CONFIGURATION, QUOTA, THROTTLED, FORBIDDEN, NOT_FOUND, NETWORK, OTHER }
internal class DriveServiceFailure(val kind:DriveFailureKind,val status:Int=0,val consumer:String?=null,val reason:String?=null):IOException("Drive "+kind.name){
    fun diagnostic()=listOfNotNull("DRIVE",status.takeIf{it>0}?.toString(),reason,consumer?.let{"project "+it}).joinToString(" / ")
}
internal class DriveAuthorizationFailure(val status:Int):IOException("Google authorization "+status){fun diagnostic()="GOOGLE-AUTH / "+status}
internal class DriveTokenExpired:IOException("Drive access token rejected")
internal class LegacyStorageLink:IOException("Previous storage link")
internal class DriveAccountMismatch:IOException("Drive account mismatch")
internal object StorageReliability {
    fun classify(status:Int,reasons:Set<String>):DriveFailureKind {
        val normalized=reasons.map{it.lowercase(java.util.Locale.ROOT)}.toSet()
        return when{
            normalized.any{it in setOf("accessnotconfigured","service_disabled","api_disabled","access_not_configured","developererror")}->DriveFailureKind.CONFIGURATION
            normalized.any{it in setOf("storagequotaexceeded","activeitemcreationlimitexceeded","teamdrivefilelimitexceeded")}->DriveFailureKind.QUOTA
            status==429||normalized.any{it in setOf("ratelimitexceeded","userratelimitexceeded","dailylimitexceeded","quotaexceeded","sharingratelimitexceeded","rate_limit_exceeded")}->DriveFailureKind.THROTTLED
            status==403->DriveFailureKind.FORBIDDEN
            status==404->DriveFailureKind.NOT_FOUND
            status in 500..599||status==408->DriveFailureKind.NETWORK
            else->DriveFailureKind.OTHER
        }
    }
    fun error(status:Int,json:String):IOException {
        val reasons:Set<String> =runCatching{
            val e=JSONObject(json).getJSONObject("error")
            val result=mutableSetOf<String>()
            for(key in listOf("errors","details")){
                val entries=e.optJSONArray(key)?:continue
                for(i in 0 until entries.length())entries.optJSONObject(i)?.optString("reason")?.takeIf{it.isNotBlank()}?.let{result.add(it)}
            }
            result
        }.getOrDefault(emptySet())
        if(status==401)return DriveTokenExpired()
        if(status==403&&reasons.any{it.equals("insufficientPermissions",true)||it.equals("ACCESS_TOKEN_SCOPE_INSUFFICIENT",true)})return DriveConsentRequired()
        val consumer=runCatching{
            val details=JSONObject(json).getJSONObject("error").optJSONArray("details")?:return@runCatching null
            (0 until details.length()).mapNotNull{i->details.optJSONObject(i)?.optJSONObject("metadata")?.optString("consumer")?.let{Regex("^projects/([0-9]{1,20})$").matchEntire(it)?.groupValues?.get(1)}}.firstOrNull()
        }.getOrNull()
        val reason=reasons.firstOrNull{it.matches(Regex("[A-Za-z0-9_]{1,64}"))}
        return DriveServiceFailure(classify(status,reasons),status,consumer,reason)
    }
    fun retryable(e:Exception):Boolean=when(e){
        is DriveServiceFailure->e.kind in setOf(DriveFailureKind.NETWORK,DriveFailureKind.THROTTLED)
        is DriveAuthorizationFailure->e.status in setOf(7,8,14,15,17)
        is java.net.SocketException,is java.net.SocketTimeoutException,is java.net.UnknownHostException,is java.util.concurrent.TimeoutException->true
        else->false
    }
    fun canWriteFolder(canList:Boolean,canAdd:Boolean,trashed:Boolean)=canList&&canAdd&&!trashed
}
