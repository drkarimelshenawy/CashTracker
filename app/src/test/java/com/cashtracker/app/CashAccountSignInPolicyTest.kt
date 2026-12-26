package com.cashtracker.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CashAccountSignInPolicyTest {
    @Test fun confirmationOnlyForUnresolvedSignedInAccountAndNotDuringRetry() {
        for(account in listOf(false,true))for(unresolved in listOf(false,true))for(busy in listOf(false,true))
            assertEquals(account&&unresolved&&!busy,CashAccountSignInPolicy.showRetry(account,unresolved,busy))
    }
    @Test fun successfulSignInRegistersOnceWithoutAnotherAction()=runBlocking {
        var calls=0
        assertTrue(CashAccountSignInPolicy.register({true},{calls++;true},{error("unexpected retry")}))
        assertEquals(1,calls)
    }
    @Test fun retryIsAutomaticAndBounded()=runBlocking {
        var calls=0;var waits=0
        assertTrue(CashAccountSignInPolicy.register({true},{++calls==2},{waits++}))
        assertEquals(2,calls);assertEquals(1,waits)
        calls=0
        assertFalse(CashAccountSignInPolicy.register({true},{calls++;false},{}))
        assertEquals(2,calls)
    }
    @Test fun accountChangeStopsRetry()=runBlocking {
        var same=true;var calls=0
        assertFalse(CashAccountSignInPolicy.register({same},{calls++;false},{same=false}))
        assertEquals(1,calls)
    }
    @Test fun cancelledSignInNeverContinues()=runBlocking {
        var calls=0
        try {
            CashAccountSignInPolicy.register({true},{calls++;throw CancellationException("cancel")},{error("unexpected retry")})
            fail("cancellation must propagate")
        }catch(_:CancellationException){}
        assertEquals(1,calls)
    }
}
