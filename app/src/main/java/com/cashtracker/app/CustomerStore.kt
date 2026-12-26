package com.cashtracker.app
import android.content.Context
import android.util.AtomicFile
import com.cashtracker.app.domain.Customer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class CustomerStore(private val context: Context) {
    private val file = AtomicFile(File(context.filesDir, "customers.json"))
    @Synchronized fun read(): List<Customer> {
        CashVault.checkActive(context)
        val bytes = try { file.readFully() } catch (e: java.io.FileNotFoundException) { return emptyList() }
        val a = JSONArray(String(bytes, Charsets.UTF_8))
        val deleted=PermanentDeletion.read(context.filesDir).catalogCustomers
        return (0 until a.length()).map { n -> val j = a.getJSONObject(n)
            Customer(j.getString("id"), j.getString("name"), j.getString("code"))
        }.filterNot{it.id in deleted}
    }
    @Synchronized fun removeFromCatalog(id:String)=synchronized(CashDataLock.lock){
        CashVault.checkActive(context)
        require(read().any{it.id==id})
        PermanentDeletion.removeCustomerFromCatalog(context,id)
    }
    @Synchronized fun add(name: String): Customer = synchronized(CashDataLock.lock) {
        CashVault.checkActive(context)
        val old = read()
        val clean = name.trim()
        require(clean.isNotBlank())
        val key = CatalogSearch.normalize(clean)
        require(key.isNotBlank())
        old.firstOrNull { CatalogSearch.normalize(it.name) == key }?.let { return@synchronized it }
        val customer = Customer(name = clean)
        val a = JSONArray()
        (old + customer).forEach { c -> a.put(JSONObject().put("id",c.id).put("name",c.name).put("code",c.code)) }
        val stream = file.startWrite()
        try { stream.write(a.toString().toByteArray(Charsets.UTF_8)); file.finishWrite(stream) }
        catch(e: Exception) { file.failWrite(stream); throw e }
        runCatching{CashSyncPrefs.queue(context)}
        return@synchronized customer
    }
}
