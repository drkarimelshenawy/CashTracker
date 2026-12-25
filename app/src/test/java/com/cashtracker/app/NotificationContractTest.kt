package com.cashtracker.app
import org.junit.Test
import org.junit.Assert.*
class NotificationContractTest {
    private val data=mapOf("projectId" to "cashtracker","appcoreNotificationId" to "n1","versionCode" to "0","title" to "Title","body" to "Body")
    @Test fun generalAndExactVersion(){assertNotNull(NotificationContract.parse(data,2));assertNotNull(NotificationContract.parse(data+("versionCode" to "2"),2))}
    @Test fun rejectWrongVersionOrMissingVersion(){listOf("1","3","bad","-1").forEach{assertNull(NotificationContract.parse(data+("versionCode" to it),2))};assertNull(NotificationContract.parse(data-"versionCode",2))}
    @Test fun rejectForeignAppAndInvalidContent(){assertNull(NotificationContract.parse(data+("projectId" to "sona3"),2));assertNull(NotificationContract.parse(data+("title" to "x".repeat(81)),2));assertNull(NotificationContract.parse(data+("appcoreNotificationId" to "bad/id"),2))}
    @Test fun presentationRouting(){
        assertEquals(NoticePresentation.BOTH,NotificationContract.parse(data,2)?.presentation)
        assertEquals(NoticePresentation.BOTH,NotificationContract.parse(data+("presentation" to "both"),2)?.presentation)
        assertEquals(NoticePresentation.INTERNAL,NotificationContract.parse(data+("presentation" to "internal"),2)?.presentation)
        assertEquals(NoticePresentation.EXTERNAL,NotificationContract.parse(data+("presentation" to "external"),2)?.presentation)
        assertNull(NotificationContract.parse(data+("presentation" to "unsupported"),2))
    }
    @Test fun dedupEvictsOldest(){val old=(1..256).map{it.toString()};assertNull(NotificationContract.remember(old,"256"));val next=NotificationContract.remember(old,"257")!!;assertEquals(256,next.size);assertEquals("2",next.first());assertEquals("257",next.last())}
}
