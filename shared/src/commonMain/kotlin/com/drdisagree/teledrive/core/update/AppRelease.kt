package com.drdisagree.teledrive.core.update

data class AppRelease(
    val version: String,
    val notes: String,
    val pageUrl: String,
    /** Teldra: o APK deste aparelho na release (null = só há a página). */
    val apkUrl: String? = null,
    val apkSize: Long = 0,
    /** SHA-256 em hexadecimal, do campo «digest» do GitHub (null = a release não o tem). */
    val apkSha256: String? = null
)
