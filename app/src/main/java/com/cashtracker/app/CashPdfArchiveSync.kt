package com.cashtracker.app

import android.content.Context
import java.io.File
import java.util.zip.ZipFile
import org.json.JSONObject
import com.cashtracker.app.domain.CollectionSheet

/**
 * Derived reports from the exact *confirmed* saved-data snapshot, not the active
 * draft. A PDF cannot change the data-sync baseline, overwrite manual exports,
 * or be restored as business data.
 */
internal object CashPdfArchiveSync {
    private const val BATCH=10
    private val sheetPath=Regex("collections/([A-Za-z0-9-]{1,80})\\.json")
    private val receiptPath=Regex("receipts/([A-Za-z0-9-]{1,80})/([a-f0-9]{64})\\.(jpg|png|webp|pdf)")
    private data class Report(val sheet:CollectionSheet,val hash:String,val receiptPaths:List<String>)

    fun run(c:Context,account:GoogleAccountSession.Account,confirmedZip:File,stillCurrent:()->Boolean){
        if(!CashSyncPrefs.pdfEnabled(c))return
        val uid=account.uid
        val includeReceipts=CashSyncPrefs.pdfReceipts(c)
        fun active() {
            check(GoogleAccountSession.current(c)?.uid==uid&&CashSyncPrefs.uid(c)==uid&&
                CashSyncPrefs.pdfEnabled(c)&&CashSyncPrefs.pdfReceipts(c)==includeReceipts)
        }
        fun state(value:String){if(GoogleAccountSession.current(c)?.uid==uid&&CashSyncPrefs.pdfEnabled(c))CashSyncPrefs.pdfState(c,uid,value)}
        CashSyncPrefs.pdfState(c,uid,"syncing")
        try{
            active()
            ZipFile(confirmedZip).use{zip->
                val entries=zip.entries().toList().filter{!it.isDirectory}
                require(entries.size<=10002&&entries.map{it.name}.distinct().size==entries.size)
                val receipts=if(includeReceipts)entries.map{it.name}.filter{receiptPath.matches(it)} else emptyList()
                val reports=entries.mapNotNull{entry->
                    val match=sheetPath.matchEntire(entry.name)?:return@mapNotNull null
                    require(entry.size in 1L..32L*1024*1024)
                    val bytes=zip.getInputStream(entry).use{it.readBytes()}
                    require(bytes.size.toLong()==entry.size)
                    val sheet=CollectionStore.decode(JSONObject(String(bytes,Charsets.UTF_8)))
                    require(sheet.id==match.groupValues[1])
                    if(sheet.number.isBlank()||sheet.agentName.isBlank()||sheet.agentCode.isBlank())return@mapNotNull null
                    val paymentIds=sheet.invoices.flatMap{it.payments}.map{it.id}.toSet()
                    val paths=receipts.filter{receiptPath.matchEntire(it)!!.groupValues[1] in paymentIds}.sorted()
                    Report(sheet,CashPdfExportPolicy.contentHash(bytes,paths,includeReceipts),paths)
                }.sortedBy{it.sheet.id}
                if(reports.isEmpty()){CashSyncPrefs.pdfCount(c,uid,0);state("synced");return}
                val drive=DriveBackupStore(DriveAuthorization.token(c,account),checkActive=::active)
                drive.verifyAccount(account.email)
                val parent=drive.pdfSyncFolder()
                val current=drive.syncedPdfs(parent).groupBy{it.sheet}
                var ready=0;var changes=0;var deferred=false;var conflict=false;var renderProblem=false
                for(report in reports){
                    active()
                    val sheet=report.sheet
                    val same=current[sheet.id].orEmpty()
                    val old=same.singleOrNull()
                    // A manually edited or duplicate managed file is not silently overwritten.
                    when(CashPdfExportPolicy.reportDecision(report.hash,same.map{it.hash to (it.md5==it.actualMd5)})){
                        CashPdfExportPolicy.ReportDecision.CONFLICT->{conflict=true;continue}
                        CashPdfExportPolicy.ReportDecision.UNCHANGED->{CashSyncPrefs.clearPendingPdfId(c,uid,sheet.id);ready++;continue}
                        else->Unit
                    }
                    if(changes>=BATCH){deferred=true;continue}
                    val temp=File.createTempFile("ctpdf-",".stage",c.cacheDir)
                    check(temp.delete()&&temp.mkdir())
                    try{
                        val attachments=report.receiptPaths.map{path->
                            val match=requireNotNull(receiptPath.matchEntire(path))
                            val entry=requireNotNull(zip.getEntry(path))
                            require(entry.size in 1L..25L*1024*1024)
                            val dest=File(temp,path.replace('/','_'))
                            zip.getInputStream(entry).use{i->dest.outputStream().use{o->i.copyTo(o)}}
                            require(dest.length()==entry.size&&CashSyncArchive.digest(dest)==match.groupValues[2])
                            val invoice=sheet.invoices.first{inv->inv.payments.any{p->p.id==match.groupValues[1]}}
                            val payment=invoice.payments.first{it.id==match.groupValues[1]}
                            (invoice.customer.name+" — "+invoice.number+" — "+payment.reference) to dest
                        }
                        val output=File(temp,"report.pdf")
                        try{output.outputStream().use{CollectionSheetPdf.write(c,sheet,it,attachments)}}
                        catch(_:Exception){renderProblem=true;continue}
                        active()
                        val id=old?.id ?: CashSyncPrefs.pendingPdfId(c,uid,sheet.id) ?: drive.generatePdfId().also{
                            CashSyncPrefs.pendingPdfId(c,uid,sheet.id,it)
                        }
                        // Re-list before creating. A second device may have created
                        // this sheet while the PDF was rendering.
                        val fresh=drive.syncedPdfs(parent).filter{it.sheet==sheet.id}
                        if(fresh.size>1){conflict=true;continue}
                        val latest=fresh.singleOrNull()
                        if(latest!=null&&latest.md5!=latest.actualMd5){conflict=true;continue}
                        if(latest?.hash!=report.hash){
                            // Never replace an observed newer/different revision.
                            if(latest!=null&&old!=null&&latest.hash!=old.hash){deferred=true;continue}
                            if(latest!=null&&old==null){deferred=true;continue}
                            if(latest==null&&old!=null){deferred=true;continue}
                            if(!stillCurrent()){deferred=true;break}
                            drive.putSyncedPdf(output,CashPdfExportPolicy.fileName(sheet.number,sheet.date.toString()),parent,
                                sheet.id,report.hash,latest?.id?:id,latest!=null)
                            changes++
                        }
                        CashSyncPrefs.clearPendingPdfId(c,uid,sheet.id);ready++
                    }finally{temp.deleteRecursively()}
                }
                CashSyncPrefs.pdfCount(c,uid,ready)
                state(if(conflict)"conflict" else if(renderProblem)"render" else if(deferred)"pending" else "synced")
            }
        }catch(e:Exception){
            // Do not let report-generation/upload failures alter the successful
            // financial-data sync baseline. Next sync retries remaining reports.
            state(if(e is DriveConsentRequired)"permission" else "pending")
        }
    }
}
