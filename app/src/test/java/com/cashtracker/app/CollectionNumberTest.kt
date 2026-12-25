package com.cashtracker.app

import org.junit.Assert.*
import org.junit.Test
class CollectionNumberTest {
    @Test fun arabicAndWesternNumbersIdentifySameSheet(){
        assertEquals("3",collectionNumberKey("٠٠٣"))
        assertEquals(collectionNumberKey("٣"),collectionNumberKey("3"))
        assertEquals("a-3",collectionNumberKey(" A-3 "))
    }
    @Test fun newNumbersFollowHighestExistingNumberNotCount(){
        assertEquals("1",nextCollectionNumber(emptyList()))
        assertEquals("12",nextCollectionNumber(listOf("٢","11","003","abc")))
        assertEquals("10000000000000000000000",nextCollectionNumber(listOf("9999999999999999999999")))
    }
}
