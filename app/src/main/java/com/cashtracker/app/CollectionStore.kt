package com.cashtracker.app

import android.content.Context
import android.util.AtomicFile
import com.cashtracker.app.domain.*
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.time.LocalDate

class DuplicateCollectionNumberException: IllegalArgumentException("Duplicate collection number")

class CollectionStore(private val context: Context) {
    private val dir = File(context.filesDir, "collections").apply { mkdirs() }
    private fun file(id: String): AtomicFile {
        require(id.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        return AtomicFile(File(dir, "$id.json"))
    }
    @Synchronized fun save(sheet: CollectionSheet):Unit = synchronized(CashDataLock.lock) {
        CashVault.checkActive(context)
        // The collection editor owns invoices only. Preserve the current separate company ledger.
        val existing=if(sheet.id in ids()) read(sheet.id) else null
        writeSheet(sheet.copy(remittances=existing?.remittances ?: sheet.remittances),existing)
    }
    private fun writeSheet(sheet:CollectionSheet,existing:CollectionSheet?):Unit {
        require(PermanentDeletion.read(context.filesDir).filter(sheet)==sheet) { "Deleted record" }
        val target = file(sheet.id)
        val key=collectionNumberKey(sheet.number)
        if(key.isNotBlank() && collectionNumberKey(existing?.number.orEmpty())!=key && findNumber(sheet.number).any{it.id!=sheet.id}) throw DuplicateCollectionNumberException()
        val bytes = encode(sheet).toString().toByteArray(Charsets.UTF_8)
        val stream = target.startWrite()
        try { stream.write(bytes); target.finishWrite(stream) }
        catch (e: Exception) { target.failWrite(stream); throw e }
        runCatching{CashSyncPrefs.queue(context)}
    }
    /** Fresh saved values, never a draft or stale UI snapshot. Receipt and record share the data lock. */
    @Synchronized fun addRemittance(id:String, amount:java.math.BigDecimal, uri:android.net.Uri):CollectionSheet = synchronized(CashDataLock.lock) {
        CashVault.checkActive(context)
        val current=read(id)
        val entry=CompanyRemittance(amount=amount)
        val updated=current.addRemittance(entry)
        val receipts=ReceiptStore(context,remittancePhoto=true)
        val attachment=receipts.add(entry.id,uri)
        try { writeSheet(updated,current) }
        catch(e:Exception) { runCatching{receipts.remove(entry.id,attachment)};throw e }
        updated
    }
    @Synchronized fun deleteRemittance(id:String, remittanceId:String):CollectionSheet = synchronized(CashDataLock.lock) {
        CashVault.checkActive(context)
        val current=read(id)
        require(current.remittances.any{it.id==remittanceId})
        PermanentDeletion.deleteRemittance(context,current,remittanceId)
        read(id)
    }
    @Synchronized fun read(id: String): CollectionSheet = synchronized(CashDataLock.lock){requireNotNull(PermanentDeletion.read(context.filesDir).filter(decode(JSONObject(String(file(id).readFully(), Charsets.UTF_8)))))}
    @Synchronized fun ids(): List<String> = synchronized(CashDataLock.lock){
        CashVault.checkActive(context)
        val removed=PermanentDeletion.read(context.filesDir).sheets
        dir.listFiles().orEmpty().mapNotNull {
        when {
            it.name.endsWith(".json") -> it.name.removeSuffix(".json")
            it.name.endsWith(".json.bak") -> it.name.removeSuffix(".json.bak")
            else -> null
        }
    }.distinct().filterNot{it in removed}.sorted()
    }
    @Synchronized fun findNumber(number:String):List<CollectionSheet> {
        CashVault.checkActive(context)
        val key=collectionNumberKey(number)
        return if(key.isBlank()) emptyList() else ids().map{read(it)}.filter{collectionNumberKey(it.number)==key}
    }
    @Synchronized fun nextNumber():String=nextCollectionNumber(ids().map{read(it).number})
    companion object {
        fun encode(s: CollectionSheet): JSONObject = JSONObject().apply {
            put("schema", 1); put("id", s.id); put("number", s.number)
            put("agentCode", s.agentCode); put("agentName", s.agentName); put("date", s.date.toString())
            if(s.remittances.isNotEmpty())put("remittances", JSONArray().apply { s.remittances.forEach { r -> put(JSONObject().put("id",r.id).put("amount",r.amount.toPlainString()).put("date",r.date.toString())) } })
            put("invoices", JSONArray().apply { s.invoices.forEach { i -> put(JSONObject().apply {
                put("id", i.id); put("number", i.number); put("amount", i.amount.toPlainString()); put("notes", i.notes)
                put("customer", JSONObject().apply { put("id", i.customer.id); put("name", i.customer.name); put("code", i.customer.code) })
                put("payments", JSONArray().apply { i.payments.forEach { p -> put(JSONObject().apply {
                    put("id", p.id); put("amount", p.amount.toPlainString()); put("method", p.method.name); put("reference", p.reference)
                }) } })
            }) } })
        }
        fun decode(j: JSONObject): CollectionSheet {
            require(j.getInt("schema") == 1)
            val rows = j.getJSONArray("invoices")
            return CollectionSheet(id = j.getString("id"), number = j.getString("number"), agentCode = j.getString("agentCode"),
                agentName = j.getString("agentName"), date = LocalDate.parse(j.getString("date")),
                remittances = j.optJSONArray("remittances")?.let{a->(0 until a.length()).map{n->val r=a.getJSONObject(n);CompanyRemittance(r.getString("id"),r.getString("amount").toBigDecimal(),LocalDate.parse(r.getString("date")))}}.orEmpty(),
                invoices = (0 until rows.length()).map { n ->
                    val i = rows.getJSONObject(n); val c = i.getJSONObject("customer"); val ps = i.getJSONArray("payments")
                    Invoice(id = i.getString("id"), customer = Customer(c.getString("id"), c.getString("name"), c.getString("code")),
                        number = i.getString("number"), amount = i.getString("amount").toBigDecimal(), notes = i.getString("notes"),
                        payments = (0 until ps.length()).map { k -> val p = ps.getJSONObject(k)
                            Payment(p.getString("id"), p.getString("amount").toBigDecimal(), PaymentMethod.valueOf(p.getString("method")), p.getString("reference"))
                        })
                })
        }
    }
}
