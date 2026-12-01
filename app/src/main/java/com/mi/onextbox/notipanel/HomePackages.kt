package com.mi.onextbox.notipanel

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/** Every installed launcher (HOME activity) package, except Settings' fallback home. */
internal fun queryHomePackages(context: Context): Set<String> {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    return context.packageManager.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)
        .mapTo(mutableSetOf()) { it.activityInfo.packageName }
        .apply { remove("com.android.settings") }
}
