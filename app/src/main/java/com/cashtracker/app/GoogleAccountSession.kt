package com.cashtracker.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.gms.tasks.Tasks
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Adapted from HatchTracker GoogleAccountSession. Google identity is isolated from anonymous AppCore.
 * Local account selection uses Credential Manager; when Firebase is configured, validate with the named Google auth app.
 * Drive access must independently verify the selected account via Drive about(). Never persist an ID/access token. */
internal object GoogleAccountSession {
    private const val NAME="cashtracker-google-account"
    // Public OAuth web client from the supplied CashTracker registration in appcore-2026.
    private const val CLIENT="316863421809-fhjbra0e6d4vf10gnnc6bcj0rodvaegp.apps.googleusercontent.com"
    data class Account(val uid:String,val name:String,val email:String,val photo:String?)
    data class SignInResult(val account:Account,val complete:Boolean)
    private fun prefs(c:Context)=c.getSharedPreferences("ct_google_identity",Context.MODE_PRIVATE)
    @Synchronized private fun auth(c:Context):FirebaseAuth{
        val app=FirebaseApp.getApps(c).firstOrNull{it.name==NAME}?:FirebaseApp.initializeApp(c.applicationContext,FirebaseApp.getInstance().options,NAME)
        return FirebaseAuth.getInstance(app)
    }
    fun current(c:Context):Account?{
        if(!CashVault.valid(c))return null
        val p=prefs(c);val email=p.getString("email",null)?:return null
        if(AppCoreInstallation.configured()){
            val u=runCatching{auth(c).currentUser}.getOrNull()?:return null
            if(u.isAnonymous||!u.isEmailVerified||u.email?.equals(email,true)!=true||u.providerData.none{it.providerId=="google.com"})return null
        }
        return Account(email.lowercase(java.util.Locale.ROOT),p.getString("name","").orEmpty(),email,p.getString("photo",null))
    }
    /** Business UI requires a verified, nonanonymous Google Firebase identity, never local preferences alone. */
    fun verifiedFirebaseUid(c:Context):String? {
        val raw=if(c is CashVaultContext)c.baseContext else c
        if(!AppCoreInstallation.configured())return null
        val email=prefs(raw).getString("email",null)?:return null
        val u=runCatching{auth(raw).currentUser}.getOrNull()?:return null
        if(u.isAnonymous||!u.isEmailVerified||u.email?.equals(email,true)!=true||u.providerData.none{it.providerId=="google.com"})return null
        return u.uid.takeIf{it.isNotBlank()&&it.length<=128}
    }
    fun verifiedForAccess(c:Context):Boolean = CashVault.valid(c)&&verifiedFirebaseUid(c)!=null
    @Synchronized fun vaultSessionEpoch(c:Context):String? {
        val raw=if(c is CashVaultContext)c.baseContext else c
        val uid=verifiedFirebaseUid(raw)?:return null
        val p=prefs(raw)
        val existing=p.getString("vault_session_epoch",null)
        if(!existing.isNullOrBlank()&&p.getString("vault_session_uid",null)==uid)return existing
        val next=java.util.UUID.randomUUID().toString()
        check(p.edit().putString("vault_session_uid",uid).putString("vault_session_epoch",next).commit())
        return next
    }

    fun registryRetryRequired(c:Context):Boolean =
        AppCoreInstallation.configured() && current(c)!=null && prefs(c).getBoolean("registry_retry_required",false)

    suspend fun signIn(activity:ComponentActivity,expectedEmail:String?=null):SignInResult{
        CashVault.prepareLegacy(activity) // freeze ownership before choosing a new account
        val option=GetSignInWithGoogleOption.Builder(CLIENT).build()
        val result=CredentialManager.create(activity).getCredential(activity,GetCredentialRequest.Builder().addCredentialOption(option).build())
        val cred=result.credential
        require(cred is CustomCredential&&cred.type==GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)
        val google=GoogleIdTokenCredential.createFrom(cred.data)
        var email=google.id;var name=google.displayName.orEmpty();var photo=google.profilePictureUri?.toString()
        // Retry confirms the selected account, without silently switching to a different one.
        require(expectedEmail==null || email.equals(expectedEmail,true))
        val previous=current(activity)
        // A different account starts only after the previous session has been explicitly signed out.
        require(previous==null||email.equals(previous.email,true)){"Sign out before switching Google accounts"}
        if(AppCoreInstallation.configured()){
            val user=withContext(Dispatchers.IO){Tasks.await(auth(activity).signInWithCredential(GoogleAuthProvider.getCredential(google.idToken,null)),30,TimeUnit.SECONDS).user}
            require(user!=null&&!user.isAnonymous&&user.isEmailVerified&&user.email?.equals(email,true)==true)
            email=requireNotNull(user.email);name=user.displayName.orEmpty();photo=user.photoUrl?.toString()
        }
        require(email.isNotBlank())
        val p=prefs(activity)
        val configured=AppCoreInstallation.configured()
        // Persist unresolved state with the selected account. An interrupted attempt can be retried after reopening.
        check(p.edit().putString("email",email).putString("name",name).putString("photo",photo)
            .putBoolean("registry_retry_required",configured).commit())
        val account=checkNotNull(current(activity))
        if(verifiedForAccess(activity)){CashVault.open(activity);CashSyncPrefs.schedule(activity)}
        // One explicit Google sign-in completes both the local session and the verified account registration.
        val complete=!configured || CashAccountSignInPolicy.register(
            canAttempt={current(activity)?.email?.equals(account.email,true)==true},
            attempt={CashAccountReporter.register(activity,account.email,true)},
            pause={delay(1200)}
        )
        if(complete && current(activity)?.email?.equals(account.email,true)==true)
            check(p.edit().putBoolean("registry_retry_required",false).commit())
        return SignInResult(account,complete)
    }
    /** Uses the already verified, isolated Google session; tokens never enter local preferences. */
    internal fun registryIdentityToken(c:Context,email:String,forceRefresh:Boolean=true):String {
        check(AppCoreInstallation.configured() && current(c)?.email?.equals(email,true)==true)
        val user=requireNotNull(auth(c).currentUser)
        check(!user.isAnonymous && user.isEmailVerified && user.email?.equals(email,true)==true &&
            user.providerData.any{it.providerId=="google.com"})
        val result=Tasks.await(user.getIdToken(forceRefresh),20,TimeUnit.SECONDS)
        check(result.claims["email_verified"]==true && current(c)?.email?.equals(email,true)==true)
        return requireNotNull(result.token).also{check(it.isNotBlank())}
    }
    suspend fun signOut(c:Context){
        runCatching{CashLicenseRuntime.clearForSignOut(c)}
        if(verifiedForAccess(c)){CashSyncPrefs.unlink(c);CashSyncPrefs.pauseForAccountSwitch(c)}
        synchronized(CashDataLock.lock){
            if(AppCoreInstallation.configured())auth(c).signOut()
            check(prefs(c).edit().clear().commit())
        }
        CredentialManager.create(c).clearCredentialState(ClearCredentialStateRequest())
    }
}
