package com.cashtracker.app

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import org.json.JSONObject

/** Supports the normal google-services Gradle build and locally provisioned, signed APKs.
 * The optional asset contains only the authorized CashTracker client configuration. */
class CashApplication:Application(){
    override fun onCreate(){
        super.onCreate()
        if(FirebaseApp.getApps(this).any{it.name==FirebaseApp.DEFAULT_APP_NAME})return
        runCatching{
            val config=assets.open("cash-firebase.json").bufferedReader().use{JSONObject(it.readText())}
            require(config.getString("package") == packageName && config.getString("projectId")=="appcore-2026")
            require(config.getString("applicationId")==CASH_FIREBASE_APP)
            val options=FirebaseOptions.Builder().setApplicationId(config.getString("applicationId"))
                .setApiKey(config.getString("apiKey")).setProjectId(config.getString("projectId"))
                .setGcmSenderId(config.getString("senderId"))
            config.optString("storageBucket").takeIf{it.isNotBlank()}?.let{options.setStorageBucket(it)}
            FirebaseApp.initializeApp(this,options.build())
        }
    }
}
internal const val CASH_FIREBASE_APP="1:316863421809:android:606949df6ce237754f2ad0"
