package com.cashtracker.app
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class CashBulletinContractTest{
    private fun payload(app:String="cashtracker",revision:Long=1,active:Boolean=true,title:String="رسالة",body:String="CashTracker")=JSONObject()
        .put("fields",JSONObject()
            .put("appId",JSONObject().put("stringValue",app))
            .put("title",JSONObject().put("stringValue",title))
            .put("body",JSONObject().put("stringValue",body))
            .put("active",JSONObject().put("booleanValue",active))
            .put("revision",JSONObject().put("integerValue",revision.toString()))
            .put("updatedAt",JSONObject().put("timestampValue","2026-12-25T18:00:00Z"))).toString()
    @Test fun isolatedProductionContractAndLimits(){
        assertEquals("publicBulletins/cashtracker",CashBulletinContract.PATH)
        assertEquals(1L,CashBulletinContract.parse(payload()).revision)
        assertTrue(runCatching{CashBulletinContract.parse(payload(app="hatchtracker"))}.isFailure)
        assertTrue(runCatching{CashBulletinContract.parse(payload(revision=0))}.isFailure)
        assertTrue(runCatching{CashBulletinContract.parse(payload(title=" "))}.isFailure)
        assertTrue(runCatching{CashBulletinContract.parse(payload(body="x".repeat(1001)))}.isFailure)
    }
    @Test fun rejectsRollbackAndSameRevisionMutation(){
        val prior=CashBulletinContract.parse(payload(revision=3))
        assertFalse(CashBulletinContract.accepts(CashBulletinContract.parse(payload(revision=2)),prior))
        assertFalse(CashBulletinContract.accepts(CashBulletinContract.parse(payload(revision=3,title="Changed")),prior))
        assertTrue(CashBulletinContract.accepts(prior,prior))
        assertTrue(CashBulletinContract.accepts(CashBulletinContract.parse(payload(revision=4,active=false)),prior))
    }
    @Test fun dismissalExpiryAndRevoke(){
        val active=CashBulletinContract.parse(payload(revision=3))
        assertTrue(CashBulletinContract.visible(active,2,1000,2000))
        assertFalse(CashBulletinContract.visible(active,3,1000,2000))
        assertFalse(CashBulletinContract.visible(active,2,1000,999))
        assertFalse(CashBulletinContract.visible(active,2,1000,1000+CashBulletinContract.CACHE_TTL_MS))
        assertFalse(CashBulletinContract.visible(CashBulletinContract.parse(payload(revision=4,active=false)),2,1000,2000))
    }
}
