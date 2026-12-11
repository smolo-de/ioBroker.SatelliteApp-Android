package com.example.ava.esphome.android

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/** versionName of this app, "" if unknown (reported as `project_version` in the device info). */
fun Context.appVersionName(): String = try {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
    else
        @Suppress("DEPRECATION") packageManager.getPackageInfo(packageName, 0)
    info.versionName ?: ""
} catch (e: PackageManager.NameNotFoundException) {
    ""
}
