package com.grant.freestreaminghub.data

import java.io.File

/** The desktop app doesn't update itself (reinstall with scripts/install_desktop.cmd): updates off. */
object AppInstaller {
    const val supported = false
    val versionCode: Int get() = 0
    fun canInstall(): Boolean = false
    fun openPermissionSettings() = Unit
    fun downloadFile(): File = File.createTempFile("update", ".apk")
    fun archiveVersionCode(file: File): Int? = null
    fun install(file: File) = Unit
}
