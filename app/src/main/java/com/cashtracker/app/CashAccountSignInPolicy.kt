package com.cashtracker.app

import kotlinx.coroutines.CancellationException

/** Retry once only inside the same explicit Google sign-in action; never after account changes. */
internal object CashAccountSignInPolicy {
    fun showRetry(hasAccount:Boolean,unresolved:Boolean,busy:Boolean):Boolean =
        hasAccount && unresolved && !busy

    suspend fun register(canAttempt:()->Boolean,attempt:suspend ()->Boolean,pause:suspend ()->Unit):Boolean {
        repeat(2) { index ->
            if(!canAttempt())return false
            val saved=try{attempt()}catch(e:CancellationException){throw e}catch(_:Exception){false}
            if(saved)return canAttempt()
            if(index==0)pause()
        }
        return false
    }
}
