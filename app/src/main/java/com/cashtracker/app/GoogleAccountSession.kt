package com.cashtracker.app

import android.content.Context
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit

/** Explicit Google account identity, separate from anonymous AppCore Firebase authentication.
 * Adapted from the HatchTracker account session; no token is persisted by CashTracker. */
@Suppress("DEPRECATION")
internal object GoogleAccountSession {
    data class Account(val uid:String,val name:String,val email:String,val photo:String?)
    fun client(c:Context)=GoogleSignIn.getClient(c,GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).requestEmail().requestProfile().build())
    fun current(c:Context):Account?=GoogleSignIn.getLastSignedInAccount(c)?.let {
        val uid=it.id;val email=it.email
        if(uid.isNullOrBlank()||email.isNullOrBlank())null else Account(uid,it.displayName.orEmpty(),email,it.photoUrl?.toString())
    }
    fun signOut(c:Context){
        CashSyncPrefs.unlink(c)
        Tasks.await(client(c).signOut(),30,TimeUnit.SECONDS)
    }
}
