package com.cashtracker.app

import java.security.MessageDigest
import java.util.UUID

/** Bounded retries for replay-safe operations only. Never retry a permission denial or conflict. */
internal object DriveRecovery {
    fun <T> execute(renew:()->Unit,wait:(Long)->Unit={Thread.sleep(it)},action:()->T):T{
        var renewed=false
        var retries=0
        while(true){
            try{return action()}
            catch(e:DriveTokenExpired){
                if(renewed)throw DriveAuthorizationFailure(401)
                renewed=true
                renew()
            }
            catch(e:Exception){
                if(!StorageReliability.retryable(e)||retries>=2)throw e
                wait(500L shl retries)
                retries++
            }
        }
    }
    /** Journal the reservation before issuing any mutation; an acknowledged creation
     * can be recovered after process death without reusing a new ID. */
    fun reserve(read:()->String?,generate:()->String,save:(String)->Unit):String{
        return read()?:generate().also{save(it)}
    }
    fun <T:Any> createOrRecover(read:()->T?,create:()->T):T{
        return read()?:try{create()}catch(e:DriveServiceFailure){
            if(e.status==409)read()?:throw e else throw e
        }
    }
    fun key(vararg parts:String):String{
        val md=MessageDigest.getInstance("SHA-256")
        parts.forEach{val b=it.toByteArray(Charsets.UTF_8);md.update(java.nio.ByteBuffer.allocate(4).putInt(b.size).array());md.update(b)}
        return md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
    fun revision(device:String,hash:String,parents:List<String>)=
        UUID.nameUUIDFromBytes(key(device,hash,*parents.sorted().toTypedArray()).toByteArray(Charsets.UTF_8)).toString()
}
