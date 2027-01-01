package com.example.core

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean,
    val iconBitmap: Bitmap?
)

object InstalledAppsProvider {

    /**
     * Lists user-launchable installed apps using standard MAIN/LAUNCHER intent queries
     * (does not require QUERY_ALL_PACKAGES).
     */
    suspend fun loadLaunchableApps(context: Context): List<InstalledAppItem> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        val resolves = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }

        val seen = HashSet<String>()
        val result = ArrayList<InstalledAppItem>(resolves.size)
        for (ri in resolves) {
            val ai = ri.activityInfo?.applicationInfo ?: continue
            val pkg = ai.packageName ?: continue
            if (pkg == selfPkg || !seen.add(pkg)) continue

            val label = runCatching { ri.loadLabel(pm).toString().trim() }
                .getOrNull()
                ?.ifBlank { pkg } ?: pkg
            val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            val iconBmp = runCatching {
                drawableToSmallBitmap(ri.loadIcon(pm), 96)
            }.getOrNull()

            result.add(
                InstalledAppItem(
                    packageName = pkg,
                    label = label,
                    isSystemApp = isSystem,
                    iconBitmap = iconBmp
                )
            )
        }
        result.sortedWith(compareBy({ it.label.lowercase() }, { it.packageName }))
    }

    private fun drawableToSmallBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            val bmp = drawable.bitmap
            return if (bmp.width > sizePx || bmp.height > sizePx) {
                Bitmap.createScaledBitmap(bmp, sizePx, sizePx, true)
            } else {
                bmp
            }
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }
}
