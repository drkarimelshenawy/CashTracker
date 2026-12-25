package com.cashtracker.app
import org.junit.Assert.*
import org.junit.Test
class UpdatePromptGateTest {
    @Test fun firstForegroundAndThrottledRepeats(){
        val gate=UpdatePromptGate()
        assertTrue(gate.allow(0,false,false))
        assertFalse(gate.allow(1,false,false))
        assertFalse(gate.allow(3599999,false,false))
        assertTrue(gate.allow(3600000,false,false))
    }
    @Test fun manualBypassesThrottleButNeverConcurrentTransfer(){
        val gate=UpdatePromptGate()
        assertTrue(gate.allow(100,false,false))
        assertTrue(gate.allow(101,true,false))
        assertFalse(gate.allow(102,true,true))
        assertFalse(gate.allow(103,false,true))
        assertFalse(gate.allow(104,false,false))
    }
    @Test fun busyDoesNotConsumeAutomaticCheck(){
        val gate=UpdatePromptGate()
        assertFalse(gate.allow(0,false,true))
        assertTrue(gate.allow(1,false,false))
    }
}
