package com.cashtracker.app

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PostUpdatePolicyTest {
    @Test fun newInstallDoesNotShowAndLegacyUpgradeDoes(){
        assertEquals(0L,PostUpdatePolicy.pending(0,10,1000,1000,0))
        assertEquals(10L,PostUpdatePolicy.pending(0,10,1000,2000,0))
        assertEquals(10L,PostUpdatePolicy.pending(9,10,1000,2000,0))
        assertEquals(0L,PostUpdatePolicy.pending(10,10,1000,2000,0))
    }
    @Test fun pendingSurvivesReopenAndReplacesOnlyWithNewerBuild(){
        assertEquals(10L,PostUpdatePolicy.pending(10,10,1000,2000,10))
        assertEquals(11L,PostUpdatePolicy.pending(10,11,1000,3000,10))
        assertEquals(0L,PostUpdatePolicy.pending(11,10,1000,3000,11))
    }
    private fun fields(enabled:Boolean=true,intro:Boolean=true,body:String="ميزة جديدة",build:Long=10):JSONObject=JSONObject().apply{
        fun str(k:String,v:String){put(k,JSONObject().put("stringValue",v))}
        fun int(k:String,v:Long){put(k,JSONObject().put("integerValue",v.toString()))}
        fun bool(k:String,v:Boolean){put(k,JSONObject().put("booleanValue",v))}
        int("schemaVersion",1);str("projectId","cashtracker");str("platform","android");str("channel","production")
        int("versionCode",build);str("versionName","1.0.9");bool("enabled",enabled);str("body",body);bool("developerIntro",intro)
    }
    @Test fun exactRecordAndOptInOnly(){
        assertEquals(PostUpdateNotice(10,"1.0.9",true,"ميزة جديدة",true),PostUpdatePolicy.parse(fields(),10))
        assertFalse(PostUpdatePolicy.parse(fields(enabled=false,intro=false,body=""),10).enabled)
        assertTrue(runCatching{PostUpdatePolicy.parse(fields(),11)}.isFailure)
        assertTrue(runCatching{PostUpdatePolicy.parse(fields(false,true,""),10)}.isFailure)
        assertTrue(runCatching{PostUpdatePolicy.parse(fields(true,false,""),10)}.isFailure)
    }
}
