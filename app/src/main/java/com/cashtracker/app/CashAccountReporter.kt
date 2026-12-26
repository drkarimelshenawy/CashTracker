package com.cashtracker.app

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/** Explicit successful Google sign-in or re-authentication; account privacy policy available; no device/financial data or tokens stored. */
internal object CashAccountReporter {
    @Volatile private var installed = false
    @Synchronized private fun installAttestation() {
        if (!installed) {
            FirebaseAppCheck.getInstance(FirebaseApp.getInstance()).installAppCheckProviderFactory(
                PlayIntegrityAppCheckProviderFactory.getInstance())
            installed = true
        }
    }
    internal fun appCheckToken():String {
        installAttestation()
        return Tasks.await(FirebaseAppCheck.getInstance(FirebaseApp.getInstance())
            .getAppCheckToken(false),30,TimeUnit.SECONDS).token.also { check(it.isNotBlank()) }
    }
    suspend fun register(c: Context, email: String, consent: Boolean): Boolean = withContext(Dispatchers.IO) {
        check(consent && AppCoreInstallation.configured())
        val identity = GoogleAccountSession.registryIdentityToken(c,email)
        val attestation = appCheckToken()
        check(GoogleAccountSession.current(c)?.email?.equals(email,true)==true && attestation.isNotBlank())
        val connection=URL(CashAccountGatewayContract.ENDPOINT).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects=false;connection.requestMethod="POST"
            connection.connectTimeout=10000;connection.readTimeout=15000;connection.doOutput=true
            connection.setRequestProperty("Authorization","Bearer "+identity)
            connection.setRequestProperty("X-Firebase-AppCheck",attestation)
            connection.setRequestProperty("Content-Type","application/json")
            connection.setRequestProperty("Cache-Control","no-store")
            val payload=CashAccountGatewayContract.payload(BuildConfig.VERSION_CODE,consent).toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(payload.size)
            connection.outputStream.use{it.write(payload)}
            val code=connection.responseCode
            val response=(if(code in 200..299)connection.inputStream else connection.errorStream)?.use{input->
                val bytes=ByteArray(4097);var n=0
                while(n<bytes.size){val got=input.read(bytes,n,bytes.size-n);if(got<=0)break;n+=got}
                if(n>4096)"" else String(bytes,0,n,Charsets.UTF_8)
            }.orEmpty()
            CashAccountGatewayContract.accepted(code,response)
        } finally { connection.disconnect() }
    }
}
