package com.cashtracker.app

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.cashtracker.app.domain.*
import java.io.File
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class CashVaultIsolationTest {
    @Test fun accountWorkspacesAndBackupsStayIndependentAfterSwitch(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val parent=File(base.cacheDir,"vault-test-"+UUID.randomUUID()).apply{mkdirs()}
        val uidA="test-a-"+UUID.randomUUID();val uidB="test-b-"+UUID.randomUUID()
        var active=uidA
        fun workspace(uid:String,name:String)=CashVaultContext(base,CashVault.key(uid),
            File(parent,name+"-data").apply{mkdirs()},File(parent,name+"-cache").apply{mkdirs()},{true}){active==uid}
        val a=workspace(uidA,"a")
        val b=workspace(uidB,"b")
        try{
            val customer=Customer("customer-a","عميل A")
            val payment=Payment("pay-a",BigDecimal("20"),PaymentMethod.CASH)
            val inv=Invoice("invoice-a",customer,"1",BigDecimal("100"),listOf(payment))
            val sheet=CollectionSheet("sheet-a","1","1","مندوب A",LocalDate.now(),listOf(inv))
            val collectionsA=CollectionStore(a);collectionsA.save(sheet)
            CustomerStore(a).add("عميل A")
            val draftA=DraftStore(a);draftA.save(CollectionDraft(sheet,"","","","","CASH",""))
            val attached=File(a.filesDir,"receipts/pay-a/receipt.pdf").apply{parentFile!!.mkdirs();writeText("old account receipt")}
            val salesA=DailySalesStore(a);salesA.saveCatalog(DailySalesCatalog.companyTemplate(),emptyList())
            val report=salesA.open("مندوب A","1",LocalDate.now())
            salesA.save(report.copy(rows=report.rows.mapIndexed{i,row->if(i==0)row.copy(quarters=4)else row}))
            a.getSharedPreferences("cashtracker_agent_profile",Context.MODE_PRIVATE).edit().putString("name","مندوب A").commit()
            val exported=ByteArrayOutputStream().also{BackupExport.write(a,it)}.toByteArray()
            val localBackup=CashLocalBackups.create(a)
            assertTrue(localBackup.exists())
            active=uidB
            assertTrue(runCatching{collectionsA.ids()}.isFailure)
            assertTrue(runCatching{salesA.reports()}.isFailure)
            assertTrue(runCatching{draftA.read()}.isFailure)
            assertTrue(runCatching{BackupExport.write(a,ByteArrayOutputStream())}.isFailure)
            assertTrue(runCatching{CashSyncCoordinator.sync(a,"unused-fixture")}.isFailure)
            assertTrue(runCatching{CashSyncArchive.snapshot(a,File(parent,"forbidden.zip"))}.isFailure)
            assertTrue(CollectionStore(b).ids().isEmpty())
            assertTrue(CustomerStore(b).read().isEmpty())
            assertNull(DraftStore(b).read())
            assertTrue(ReceiptStore(b).list("pay-a").isEmpty())
            assertTrue(DailySalesStore(b).reports().isEmpty())
            assertTrue(DailySalesStore(b).catalog().isEmpty())
            assertTrue(CashLocalBackups.list(b).isEmpty())
            assertNull(b.getSharedPreferences("cashtracker_agent_profile",Context.MODE_PRIVATE).getString("name",null))
            assertTrue(runCatching{BackupRestore.restore(b,exported.inputStream())}.isFailure)
            assertTrue(runCatching{BackupRestore.restore(b,exported.inputStream(),trustedLegacy=true)}.isFailure)
            assertTrue(CollectionStore(b).ids().isEmpty())
            val own=sheet.copy(id="sheet-b",number="2",agentName="مندوب B",invoices=emptyList())
            CollectionStore(b).save(own)
            active=uidA
            assertEquals(listOf("sheet-a"),collectionsA.ids())
            assertEquals(sheet,collectionsA.read("sheet-a"))
            assertTrue(attached.exists())
            assertEquals(1,salesA.reports().single().soldCount)
            assertEquals("مندوب A",a.getSharedPreferences("cashtracker_agent_profile",Context.MODE_PRIVATE).getString("name",null))
            val secondDevice=workspace(uidA,"a-restored")
            BackupRestore.restore(secondDevice,exported.inputStream())
            assertEquals(sheet,CollectionStore(secondDevice).read("sheet-a"))
            assertEquals(1,DailySalesStore(secondDevice).reports().single().soldCount)
            active=uidB;assertEquals(own,CollectionStore(b).read("sheet-b"))
        }finally{parent.deleteRecursively()}
    }
    @Test fun legacyMoveNeverOverwritesExistingAndCanResume(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val parent=File(base.cacheDir,"vault-legacy-"+UUID.randomUUID()).apply{mkdirs()}
        try{
            val old=File(parent,"old").apply{mkdirs()};val target=File(parent,"target").apply{mkdirs()}
            val existing=File(old,"customers.json").apply{writeText("legacy")}
            val targetExisting=File(target,"customers.json").apply{writeText("other")}
            assertTrue(runCatching{CashVault.migrateFiles(old,target)}.isFailure)
            assertEquals("legacy",existing.readText());assertEquals("other",targetExisting.readText())
            targetExisting.delete()
            val signature=File(old,"agent-personal-signature.bin.bak").apply{writeText("signature")}
            CashVault.migrateFiles(old,target);CashVault.migrateFiles(old,target)
            assertFalse(existing.exists());assertFalse(signature.exists())
            assertEquals("legacy",targetExisting.readText())
            assertEquals("signature",File(target,"agent-personal-signature.bin.bak").readText())
        }finally{parent.deleteRecursively()}
    }
    @Test fun licenseLossBlocksEveryExistingScopeWithoutDeletingRecords(){
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val parent=File(base.cacheDir,"license-lock-test-"+UUID.randomUUID()).apply{mkdirs()}
        var licensed=true
        val scope=licensedStorageFixture(base,parent,allowed={licensed})
        try{
            val catalog=DailySalesStore(scope)
            catalog.saveCatalog(DailySalesCatalog.companyTemplate(),emptyList())
            val store=CollectionStore(scope)
            assertTrue(store.ids().isEmpty())
            val savedFile=File(scope.filesDir,"sales/catalog.json")
            val before=savedFile.readBytes()
            licensed=false
            assertTrue(runCatching{scope.filesDir}.isFailure)
            assertTrue(runCatching{scope.cacheDir}.isFailure)
            assertTrue(runCatching{scope.contentResolver}.isFailure)
            assertTrue(runCatching{store.ids()}.isFailure)
            assertTrue(runCatching{catalog.catalog()}.isFailure)
            assertTrue(runCatching{BackupExport.write(scope,java.io.ByteArrayOutputStream())}.isFailure)
            licensed=true
            assertArrayEquals(before,savedFile.readBytes())
            assertEquals(86,catalog.catalog().size)
        }finally{parent.deleteRecursively()}
    }
}
