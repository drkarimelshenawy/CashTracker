package com.cashtracker.app

import android.app.Activity
import android.content.Intent
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.common.api.Scope

class GoogleDriveSession(private val activity: Activity) {
    private val client = Identity.getAuthorizationClient(activity)
    fun authorize(onToken: (String) -> Unit, onResolution: (android.app.PendingIntent) -> Unit, onError: (Exception) -> Unit) {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.file")))
            .build()
        client.authorize(request).addOnSuccessListener { result ->
            if (result.hasResolution()) {
                val pending = result.pendingIntent
                if (pending != null) onResolution(pending) else onError(IllegalStateException("Missing authorization resolution"))
            } else {
                val token = result.accessToken
                if (!token.isNullOrBlank()) onToken(token) else onError(IllegalStateException("Missing access token"))
            }
        }.addOnFailureListener { onError(it) }
    }
    fun complete(data: Intent?): String {
        requireNotNull(data)
        return requireNotNull(client.getAuthorizationResultFromIntent(data).accessToken)
    }
}
