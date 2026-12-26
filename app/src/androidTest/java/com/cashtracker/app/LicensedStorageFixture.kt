package com.cashtracker.app
import android.content.Context
import java.io.File

/** Instrumentation-only test scope; never compiled into app main. */
internal fun licensedStorageFixture(base:Context,root:File,name:String="",allowed:()->Boolean={true}):CashVaultContext{
    val prefix=if(name.isBlank())"" else "$name-"
    return CashVaultContext(base,CashVault.key("test-fixture-"+root.name),
        File(root,prefix+"files").apply{mkdirs()},File(root,prefix+"cache").apply{mkdirs()},allowed){true}
}
