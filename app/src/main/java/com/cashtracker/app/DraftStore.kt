package com.cashtracker.app
import android.content.Context
import android.util.AtomicFile
import com.cashtracker.app.domain.CollectionSheet
import org.json.JSONObject
import java.io.File

data class CollectionDraft(val sheet: CollectionSheet, val customer: String, val invoice: String, val amount: String, val paid: String, val method: String, val reference: String, val notes: String = "")
class DraftStore(private val context: Context) {
    private val file = AtomicFile(File(context.filesDir,"active-draft.json"))
    fun read(): CollectionDraft? = synchronized(CashDataLock.lock) {
        CashVault.checkActive(context)
        val bytes = try { file.readFully() } catch(e: java.io.FileNotFoundException) { return@synchronized null }
        val j = JSONObject(String(bytes,Charsets.UTF_8))
        CollectionDraft(PermanentDeletion.read(context.filesDir).filter(CollectionStore.decode(j.getJSONObject("sheet"))) ?: return@synchronized null,j.getString("customer"),j.getString("invoice"),j.getString("amount"),j.getString("paid"),j.getString("method"),j.getString("reference"),j.optString("notes",""))
    }
    fun save(d: CollectionDraft) = synchronized(CashDataLock.lock) {
        CashVault.checkActive(context)
        require(PermanentDeletion.read(context.filesDir).filter(d.sheet)==d.sheet) { "Deleted draft" }
        val j = JSONObject().put("sheet",CollectionStore.encode(d.sheet)).put("customer",d.customer).put("invoice",d.invoice).put("amount",d.amount).put("paid",d.paid).put("method",d.method).put("reference",d.reference).put("notes",d.notes)
        val stream = file.startWrite()
        try { stream.write(j.toString().toByteArray(Charsets.UTF_8)); file.finishWrite(stream) }
        catch(e: Exception) { file.failWrite(stream); throw e }
    }
}
