package com.cashtracker.app

import org.json.JSONObject

internal object CashAccountGatewayContract {
    const val ENDPOINT = "https://appcore-poc.dr-karimelshenawy.workers.dev/api/v1/apps/cashtracker/registered-account"
    fun payload(version: Int, consent: Boolean): String {
        require(version in 1..2100000000 && consent)
        return JSONObject().put("versionCode", version).put("consent", true).toString()
    }
    fun accepted(status: Int, response: String): Boolean = status == 200 &&
        runCatching { JSONObject(response).optString("status") in setOf("registered", "already_registered") }.getOrDefault(false)
}
