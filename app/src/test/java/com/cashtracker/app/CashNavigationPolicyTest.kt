package com.cashtracker.app

import org.junit.Assert.*
import org.junit.Test

class CashNavigationPolicyTest {
    @Test fun editorBackReturnsToOrigin(){
        for(tab in listOf(1,3,4,5,7,13)) assertEquals(tab,CashNavigationPolicy.backSection(0,false,tab))
        assertEquals(3,CashNavigationPolicy.backSection(0,false,12))
    }
    @Test fun nestedPagesKeepParent(){
        for(page in listOf(2,4,6,8,9,10,11,12,14)) assertEquals(5,CashNavigationPolicy.backSection(page,false,3))
        assertEquals(4,CashNavigationPolicy.backSection(4,true,3))
        assertEquals(5,CashNavigationPolicy.backSection(4,false,3))
        assertEquals(3,CashNavigationPolicy.backSection(13,false,3))
    }
    @Test fun onlySubpagesGetBackHeader(){
        for(page in listOf(0,2,4,6,8,9,10,11,12,14)) assertTrue(CashNavigationPolicy.isSubpage(page,false))
        for(tab in listOf(1,3,5,7,13)) assertFalse(CashNavigationPolicy.isSubpage(tab,false))
        assertTrue(CashNavigationPolicy.isSubpage(4,true))
    }
}
