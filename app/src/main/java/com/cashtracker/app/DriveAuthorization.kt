package com.cashtracker.app

import android.accounts.Account
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

internal class DriveConsentRequired:IOException("Drive permission required")
internal class CashStorageConflict:IOException("Conflicting changes; copies retained")
internal object DriveAuthorization {
    const val SCOPE="https://www.googleapis.com/auth/drive.file"
    fun request(c:Context,a:GoogleAccountSession.Account):AuthorizationResult{
        check(GoogleAccountSession.current(c)?.uid==a.uid)
        return try{Tasks.await(Identity.getAuthorizationClient(c).authorize(AuthorizationRequest.builder()
            .setAccount(Account(a.email,"com.google")).setRequestedScopes(listOf(Scope(SCOPE))).build()),30,TimeUnit.SECONDS)}
        catch(e:java.util.concurrent.ExecutionException){val cause=e.cause;if(cause is com.google.android.gms.common.api.ApiException)throw DriveAuthorizationFailure(cause.statusCode);throw e}
        catch(e:com.google.android.gms.common.api.ApiException){throw DriveAuthorizationFailure(e.statusCode)}
    }
    fun grantedToken(result:AuthorizationResult):String{
        if(result.hasResolution())throw DriveConsentRequired()
        if(!result.grantedScopes.contains(SCOPE))throw DriveConsentRequired()
        return result.accessToken?.takeIf{it.isNotBlank()}?:throw DriveConsentRequired()
    }
    fun token(c:Context,a:GoogleAccountSession.Account)=grantedToken(request(c,a))
    fun renew(c:Context,a:GoogleAccountSession.Account,rejected:String):String{
        check(GoogleAccountSession.current(c)?.uid==a.uid)
        try{Tasks.await(Identity.getAuthorizationClient(c).clearToken(ClearTokenRequest.builder().setToken(rejected).build()),30,TimeUnit.SECONDS)}
        catch(e:java.util.concurrent.ExecutionException){val cause=e.cause;if(cause is com.google.android.gms.common.api.ApiException)throw DriveAuthorizationFailure(cause.statusCode);throw e}
        return token(c,a)
    }
}

