package com.cashtracker.app
import org.junit.Assert.*
import org.junit.Test

class UpdateNoticeContractTest {
    private val payload=mapOf("type" to "appcore_update_v2","appcoreNotificationId" to "12345678-1234-4abc-8abc-123456789abc","projectId" to "cashtracker","platform" to "android","channel" to "production","versionCode" to "6")
    private val release=AppCoreContract.Release(2,"cashtracker","android","production","published",6,false,0,
        "https://github.com/drkarimelshenawy/CashTracker/releases/download/v1.1.4/CashTracker.apk",100,"a".repeat(64),"b".repeat(64))
    @Test fun canonicalNoticeAndRejectWrongTargets(){
        assertEquals(6L,UpdateNoticeContract.parse(payload,5)?:-1L)
        listOf("type" to "other","appcoreNotificationId" to "bad/id","projectId" to "exmore","platform" to "web","channel" to "pilot").forEach{assertNull(UpdateNoticeContract.parse(payload+it,5))}
        payload.keys.forEach{assertNull(UpdateNoticeContract.parse(payload-it,5))}
    }
    @Test fun onlyNewerCanonicalBuilds(){
        listOf("0","5","-1","6.0","06","+6","2100000001","99999999999").forEach{assertNull(UpdateNoticeContract.parse(payload+("versionCode" to it),5))}
        assertNull(UpdateNoticeContract.parse(payload,6))
        assertNull(UpdateNoticeContract.parse(payload,7))
        assertNull(UpdateNoticeContract.parse(payload,0))
    }
    @Test fun receiptAndTapMustMatchLivePolicy(){
        assertTrue(UpdateNoticeContract.matches(6,release,5,1000))
        assertFalse(UpdateNoticeContract.matches(6,null,5,1000))
        assertFalse(UpdateNoticeContract.matches(6,release.copy(stopped=true),5,1000))
        assertFalse(UpdateNoticeContract.matches(6,release.copy(versionCode=7),5,1000))
        assertFalse(UpdateNoticeContract.matches(6,release.copy(availableAt=2000),5,1000))
        assertFalse(UpdateNoticeContract.matches(6,release,6,1000))
        assertFalse(UpdateNoticeContract.matches(6,release.copy(channel="pilot"),5,1000))
    }
    @Test fun dedupAcrossDifferentDeliveryIdsAndUi(){
        val seen=UpdateNoticeContract.remember(setOf(4L),6,5)!!
        assertEquals(setOf(6L),seen)
        assertNull(UpdateNoticeContract.remember(seen,6,5))
        assertEquals(setOf(7L),UpdateNoticeContract.remember(seen,7,6))
    }
    @Test fun cancelOldOrStoppedNoticeAndRespectPermission(){
        assertFalse(UpdateNoticeContract.stale(6,release,5,1000))
        assertTrue(UpdateNoticeContract.stale(6,release,6,1000))
        assertTrue(UpdateNoticeContract.stale(6,release.copy(stopped=true),5,1000))
        assertTrue(UpdateNoticeContract.stale(6,release.copy(versionCode=7),5,1000))
        assertTrue(UpdateNoticeContract.stale(6,null,5,1000))
        assertTrue(UpdateNoticeContract.canPost(true,true))
        assertFalse(UpdateNoticeContract.canPost(false,true))
        assertFalse(UpdateNoticeContract.canPost(true,false))
    }
    @Test fun ordinaryPushDoesNotAcceptUpdatePayload(){
        assertNull(NotificationContract.parse(payload+mapOf("title" to "Title","body" to "Body","versionCode" to "5"),5))
    }
}
