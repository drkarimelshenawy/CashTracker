package com.cashtracker.app
import org.junit.Assert.*
import org.junit.Test
class CashSyncDecisionTest{
    @Test fun firstDevicePublishes(){assertEquals(CashSyncCoordinator.Action.PUSH,CashSyncCoordinator.decide("a",null,null,false))}
    @Test fun blankDevicePulls(){assertEquals(CashSyncCoordinator.Action.PULL,CashSyncCoordinator.decide("empty",null,"a",true))}
    @Test fun sequentialChangesPropagate(){assertEquals(CashSyncCoordinator.Action.PUSH,CashSyncCoordinator.decide("b","a","a",false));assertEquals(CashSyncCoordinator.Action.PULL,CashSyncCoordinator.decide("a","a","b",false))}
    @Test fun conflictsDoNotOverwrite(){assertEquals(CashSyncCoordinator.Action.CONFLICT,CashSyncCoordinator.decide("b","a","c",false));assertEquals(CashSyncCoordinator.Action.CONFLICT,CashSyncCoordinator.decide("a",null,"b",false));assertEquals(CashSyncCoordinator.Action.CONFLICT,CashSyncCoordinator.decide("a","a",null,false))}
    @Test fun identicalStateDoesNotUpload(){assertEquals(CashSyncCoordinator.Action.NONE,CashSyncCoordinator.decide("a",null,"a",false))}
}
