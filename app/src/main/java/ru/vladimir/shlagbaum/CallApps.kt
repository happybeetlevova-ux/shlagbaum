package ru.vladimir.shlagbaum

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telecom.TelecomManager

/**
 * Приложения, которые умеют звонить по номеру. На магнитоле это обычно
 * Bluetooth-«Телефон», который звонит через подключённый смартфон.
 */
object CallApps {

    data class App(val pkg: String, val label: String)

    fun hasTelephony(ctx: Context): Boolean {
        val pm = ctx.packageManager
        return pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY) &&
            (Build.VERSION.SDK_INT < 33 || pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_CALLING))
    }

    fun dialIntent(ctx: Context, uri: Uri, pkg: String? = null): Intent? {
        val intent = Intent(Intent.ACTION_DIAL, uri)
        if (pkg != null) {
            return intent.setPackage(pkg).takeIf { it.resolveActivity(ctx.packageManager) != null }
        }
        val pm = ctx.packageManager
        val defaultApp = try {
            ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        } catch (_: UnsupportedOperationException) {
            null
        } catch (_: SecurityException) {
            null
        }
        if (!defaultApp.isNullOrEmpty()) {
            val defaultIntent = Intent(intent).setPackage(defaultApp)
            if (defaultIntent.resolveActivity(pm) != null) return defaultIntent
        }
        val system = pm.queryIntentActivities(intent,
            PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY)
        return system.map { it.activityInfo.packageName }.distinct().singleOrNull()?.let { intent.setPackage(it) }
    }

    fun list(ctx: Context): List<App> {
        val pm = ctx.packageManager
        val uri = Uri.parse("tel:100")
        val found = linkedMapOf<String, String>()
        for (action in arrayOf(Intent.ACTION_CALL, Intent.ACTION_DIAL)) {
            pm.queryIntentActivities(Intent(action, uri), PackageManager.MATCH_DEFAULT_ONLY).forEach {
                val pkg = it.activityInfo.packageName
                if (it.activityInfo.exported && pkg != ctx.packageName && pkg !in found)
                    found[pkg] = it.loadLabel(pm).toString()
            }
        }
        return found.map { App(it.key, it.value) }
    }

    fun launch(ctx: Context, intent: Intent): Boolean = try {
        ctx.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
