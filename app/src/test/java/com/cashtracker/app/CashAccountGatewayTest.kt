package com.cashtracker.app
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class CashAccountGatewayTest {
 @Test fun scopedRouteAndMinimalExplicitConsent(){
    assertTrue(CashAccountGatewayContract.ENDPOINT.endsWith("/apps/cashtracker/registered-account"))
    val j=JSONObject(CashAccountGatewayContract.payload(4,true))
    assertEquals(setOf("versionCode","consent"),j.keys().asSequence().toSet())
    assertEquals(4,j.getInt("versionCode"));assertTrue(j.getBoolean("consent"))
    assertTrue(runCatching { CashAccountGatewayContract.payload(4,false) }.isFailure)
 }
 @Test fun onlyConfirmedGatewayResponseIsAccepted(){
    assertTrue(CashAccountGatewayContract.accepted(200,"{\"status\":\"registered\"}"))
    assertTrue(CashAccountGatewayContract.accepted(200,"{\"status\":\"already_registered\"}"))
    assertFalse(CashAccountGatewayContract.accepted(403,"{\"status\":\"registered\"}"))
    assertFalse(CashAccountGatewayContract.accepted(200,"{}"))
 }
}
