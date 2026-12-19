package com.example.nav

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build

/**
 * Discovers installed turn-by-turn navigation apps on the device and launches deep-link routes.
 *
 * Note: Embedding turn-by-turn inside the Google Navigation SDK requires separate commercial approval
 * from Google, whereas firing native geo:/google.navigation:/waze:// intents hands off full map
 * turn-by-turn directly to the rider's preferred installed navigation app.
 */
data class InstalledNavApp(
    val label: String,
    val packageName: String,
    val icon: Drawable?,
    val launchIntent: Intent
)

object NavAppLauncher {

    private const val PKG_GOOGLE_MAPS = "com.google.android.apps.maps"
    private const val PKG_WAZE = "com.waze"

    fun discoverInstalledNavApps(
        context: Context,
        lat: Double,
        lng: Double,
        destName: String
    ): List<InstalledNavApp> {
        val pm = context.packageManager
        val results = mutableListOf<InstalledNavApp>()
        val seenPackages = hashSetOf<String>()

        // 1. Google Maps two-wheeler navigation URI (mode=l) with geo fallback
        if (isPackageInstalled(pm, PKG_GOOGLE_MAPS)) {
            val gmmIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("google.navigation:q=$lat,$lng&mode=l")
            ).apply {
                setPackage(PKG_GOOGLE_MAPS)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val finalIntent = if (gmmIntent.resolveActivity(pm) != null) {
                gmmIntent
            } else {
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(destName)})")
                ).apply {
                    setPackage(PKG_GOOGLE_MAPS)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            if (finalIntent.resolveActivity(pm) != null) {
                seenPackages.add(PKG_GOOGLE_MAPS)
                results.add(
                    InstalledNavApp(
                        label = "Google Maps",
                        packageName = PKG_GOOGLE_MAPS,
                        icon = loadAppIcon(pm, PKG_GOOGLE_MAPS),
                        launchIntent = finalIntent
                    )
                )
            }
        }

        // 2. Waze navigation deep link
        if (isPackageInstalled(pm, PKG_WAZE)) {
            val wazeIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("waze://?ll=$lat,$lng&navigate=yes")
            ).apply {
                setPackage(PKG_WAZE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (wazeIntent.resolveActivity(pm) != null) {
                seenPackages.add(PKG_WAZE)
                results.add(
                    InstalledNavApp(
                        label = "Waze",
                        packageName = PKG_WAZE,
                        icon = loadAppIcon(pm, PKG_WAZE),
                        launchIntent = wazeIntent
                    )
                )
            }
        }

        // 3. Any other geo: handler (OsmAnd, Organic Maps, HERE WeGo, Magic Earth, etc.)
        val geoUri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(destName)})")
        val geoProbe = Intent(Intent.ACTION_VIEW, geoUri)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(
                geoProbe,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(geoProbe, PackageManager.MATCH_DEFAULT_ONLY)
        }

        resolved.forEach { info ->
            val pkg = info.activityInfo?.packageName ?: return@forEach
            if (pkg == context.packageName || !seenPackages.add(pkg)) return@forEach
            val label = info.loadLabel(pm).toString().ifBlank { pkg }
            val intent = Intent(Intent.ACTION_VIEW, geoUri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            results.add(
                InstalledNavApp(
                    label = label,
                    packageName = pkg,
                    icon = runCatching { info.loadIcon(pm) }.getOrNull(),
                    launchIntent = intent
                )
            )
        }

        return results
    }

    fun launchApp(context: Context, app: InstalledNavApp): Boolean {
        return runCatching {
            context.startActivity(app.launchIntent)
            true
        }.getOrDefault(false)
    }

    fun openPlayStoreMapsFallback(context: Context) {
        val marketIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://details?id=$PKG_GOOGLE_MAPS")
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

        val opened = runCatching {
            context.startActivity(marketIntent)
            true
        }.getOrDefault(false)

        if (!opened) {
            val webIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=$PKG_GOOGLE_MAPS")
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            runCatching { context.startActivity(webIntent) }
        }
    }

    private fun isPackageInstalled(pm: PackageManager, pkg: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
            }
            true
        }.getOrDefault(false)
    }

    private fun loadAppIcon(pm: PackageManager, pkg: String): Drawable? {
        return runCatching { pm.getApplicationIcon(pkg) }.getOrNull()
    }
}
