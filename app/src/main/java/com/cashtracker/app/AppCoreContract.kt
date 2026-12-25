package com.cashtracker.app

// Local, pure release-policy gate. Not a network client or a capability declaration.
object AppCoreContract {
    const val PROJECT = "cashtracker"
    const val PLATFORM = "android"
    const val PACKAGE_ID = "com.cashtracker.app"
    const val CHANNEL = "production"
    data class Release(val schemaVersion: Int, val projectId: String, val platform: String,
        val channel: String, val state: String, val versionCode: Long, val stopped: Boolean,
        val availableAt: Long, val url: String, val size: Long, val sha256: String, val signerSha256: String)
    fun eligible(release: Release, installed: Long, now: Long, channel:String=CHANNEL): Boolean {
        val hex = Regex("[a-fA-F0-9]{64}")
        val ownRelease = Regex("https://github\\.com/drkarimelshenawy/CashTracker/releases/download/[A-Za-z0-9._-]+/[A-Za-z0-9._-]+\\.apk")
        val central = "https://github.com/drkarimelshenawy/AppCore/releases/download/appcore-cashtracker-" + release.sha256.lowercase() + "/signed.apk"
        return release.schemaVersion == 2 && release.projectId == PROJECT &&
            release.platform == PLATFORM && channel in setOf("pilot","production") && release.channel == channel && release.state == "published" &&
            !release.stopped && release.versionCode > installed && release.availableAt >= 0 &&
            release.availableAt <= now && release.size > 0 && hex.matches(release.sha256) &&
            hex.matches(release.signerSha256) && (ownRelease.matches(release.url) || release.url == central)
    }
}
