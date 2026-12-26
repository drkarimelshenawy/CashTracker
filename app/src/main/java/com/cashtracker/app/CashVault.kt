package com.cashtracker.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.runtime.staticCompositionLocalOf
import java.io.File
import java.security.MessageDigest

/** A pinned account workspace. Never resolve the current account again to choose
 * a directory for an already-started operation. The old scope becomes unusable
 * immediately when its verified Firebase identity is no longer active. */
internal class CashVaultContext internal constructor(
    base:Context, val ownerKey:String, private val dataRoot:File, private val transientRoot:File,
    private val businessAllowed:()->Boolean, private val active:()->Boolean
):ContextWrapper(base){
    init{require(ownerKey.matches(Regex("[0-9a-f]{64}")))}
    fun isActive()=active()
    fun requireActive(){check(isActive()){ "CashTracker account changed" }}
    fun requireBusiness(){requireActive();check(businessAllowed()){ "CashTracker license required" }}
    override fun getFilesDir():File {requireBusiness();return dataRoot}
    override fun getCacheDir():File {requireBusiness();return transientRoot}
    override fun getContentResolver():android.content.ContentResolver {requireBusiness();return super.getContentResolver()}
    override fun getSharedPreferences(name:String?,mode:Int):SharedPreferences {
        if(name!=null&&name in CashVault.scopedPreferences){requireActive();return super.getSharedPreferences(CashVault.prefName(name,ownerKey),mode)}
        return super.getSharedPreferences(name,mode)
    }
}
internal val LocalCashVault=staticCompositionLocalOf<Context>{error("No account workspace")}

internal object CashVault {
    const val OWNER_ENTRY="cashtracker-owner.txt"
    private const val ROOT="cash-account-vaults-v1"
    const val CACHE_ROOT="cash-account-cache-v1"
    private const val INSTALLATION="ct_vault_installation_v1"
    internal val scopedPreferences=setOf("cashtracker_agent_profile","ct_smart_storage_v1")
    private val legacyNames=setOf("collections","receipts","invoice-photos","pending-invoice-photos","customers.json","active-draft.json","deleted-ids.json","sales","ct-auto-backups","ct-sync-rollback","ct-sync-recovery","agent-personal-signature.bin")
    private fun raw(c:Context):Context=if(c is CashVaultContext)c.baseContext else c
    fun key(uid:String):String {require(uid.isNotBlank()&&uid.length<=128);return MessageDigest.getInstance("SHA-256").digest(("cashtracker-vault-v1:"+uid).toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}}
    fun prefName(name:String,key:String)=name+"_vault_"+key
    fun ownerKey(c:Context):String?=(c as? CashVaultContext)?.ownerKey
    fun currentKey(c:Context):String?=GoogleAccountSession.verifiedFirebaseUid(raw(c))?.let(::key)
    fun valid(c:Context)=c !is CashVaultContext||c.isActive()
    fun checkActive(c:Context){if(c is CashVaultContext)c.requireBusiness() else CashLicenseRuntime.requireActive(c)}
    private fun ensureDir(f:File):File{check(f.isDirectory||f.mkdirs());return f}

    /** Freeze legacy ownership BEFORE any new credential flow. An anonymous or
     * unverifiable legacy dataset is preserved in place, never assigned to the
     * next person who happens to log in. Only its previously verified owner
     * can migrate automatically. No raw email, UID or secret in directory names. */
    fun prepareLegacy(context:Context)=synchronized(CashDataLock.lock){
        val c=raw(context)
        val journal=c.getSharedPreferences(INSTALLATION,Context.MODE_PRIVATE)
        if(!journal.contains("owner")){
            val prior=currentKey(c)
            val hasRecords=c.filesDir.listFiles().orEmpty().any{it.name.removeSuffix(".new").removeSuffix(".bak") in legacyNames}||
                scopedPreferences.any{c.getSharedPreferences(it,Context.MODE_PRIVATE).all.isNotEmpty()}
            check(journal.edit().putString("owner",prior?:if(hasRecords)"unclaimed" else "none").commit())
        }
        val owner=journal.getString("owner",null)?:error("Missing vault journal")
        if(owner==currentKey(c)&&!journal.getBoolean("migrated",false)){
            val folder=ensureDir(File(ensureDir(File(c.filesDir,ROOT)),owner))
            migrateFiles(c.filesDir,folder)
            // Only the prior verified owner receives the original profile and
            // sync configuration. Copy atomically; the legacy originals remain
            // as recovery material but are no longer used by any live account.
            scopedPreferences.forEach{name->
                val dest=c.getSharedPreferences(prefName(name,owner),Context.MODE_PRIVATE)
                if(dest.all.isEmpty()){
                    val edit=dest.edit()
                    c.getSharedPreferences(name,Context.MODE_PRIVATE).all.forEach{(k,v)->
                        when(v){
                            is String->edit.putString(k,v)
                            is Boolean->edit.putBoolean(k,v)
                            is Int->edit.putInt(k,v)
                            is Long->edit.putLong(k,v)
                            is Float->edit.putFloat(k,v)
                            is Set<*>->edit.putStringSet(k,v.filterIsInstance<String>().toSet())
                            else->Unit
                        }
                    }
                    check(edit.commit())
                }
            }
            check(journal.edit().putBoolean("migrated",true).commit())
        }
    }
    /** Same-volume rename, resumable after process interruption. Never overwrite
     * a destination or erase an unknown/unclaimed legacy dataset. */
    internal fun migrateFiles(old:File,target:File){
        require(old.canonicalFile!=target.canonicalFile)
        old.listFiles().orEmpty().filter{it.name.removeSuffix(".new").removeSuffix(".bak") in legacyNames}.forEach{source->
            val dest=File(target,source.name)
            check(!dest.exists()&&source.renameTo(dest)){"Legacy workspace migration blocked; originals retained"}
        }
    }
    fun open(context:Context):CashVaultContext {
        if(context is CashVaultContext){context.requireActive();return context}
        val uid=GoogleAccountSession.verifiedFirebaseUid(context)?:error("Verified Google account required")
        prepareLegacy(context)
        val epoch=GoogleAccountSession.vaultSessionEpoch(context)?:error("Verified Google session required")
        val owner=key(uid)
        val root=ensureDir(File(ensureDir(File(context.filesDir,ROOT)),owner))
        val cache=ensureDir(File(ensureDir(File(context.cacheDir,CACHE_ROOT)),owner))
        return CashVaultContext(context,owner,root,cache,{CashLicenseRuntime.active(context)}){GoogleAccountSession.verifiedFirebaseUid(context)==uid&&GoogleAccountSession.vaultSessionEpoch(context)==epoch}.also{it.requireActive()}
    }
    fun openOrNull(c:Context):CashVaultContext? {
        if(c is CashVaultContext)return c.takeIf{it.isActive()}
        if(currentKey(c)==null)return null
        return open(c)
    }
    /** No unauthenticated reads from original preferences. This empty scratch
     * preference is used only for harmless UI/status defaults, never ownership. */
    fun preferences(c:Context,name:String):SharedPreferences{
        require(name in scopedPreferences)
        if(c is CashVaultContext)return c.getSharedPreferences(name,Context.MODE_PRIVATE)
        return openOrNull(c)?.getSharedPreferences(name,Context.MODE_PRIVATE)
            ?:raw(c).getSharedPreferences("ct_vault_locked_defaults_"+name,Context.MODE_PRIVATE)
    }
    fun hasUnclaimedLegacy(c:Context):Boolean = raw(c).getSharedPreferences(INSTALLATION,Context.MODE_PRIVATE).getString("owner",null)=="unclaimed"
    fun legacyOwner(c:Context):Boolean {
        val k=ownerKey(c)?:return false
        return raw(c).getSharedPreferences(INSTALLATION,Context.MODE_PRIVATE).getString("owner",null)==k
    }
    // Same account can read its own new archives on another device. Unknown
    // old local archives require separately verified ownership/migration.
    fun verifyArchiveOwner(c:Context,stored:String?,trustedLegacy:Boolean=false){
        val owner=ownerKey(c)?:return // pure format/storage tests use isolated fixture contexts
        checkActive(c)
        require(stored==owner || (stored==null&&trustedLegacy)){"Backup belongs to another or unknown account"}
    }
}
