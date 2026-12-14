package ru.vladimir.shlagbaum

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.TelephonyManager

/** Системное телефонное приложение, включая звонилку магнитолы. */
object CallApps {
    private const val SYSTEM_HANDLER = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
    private const val FYT_PHONE = "com.syu.bt"
    data class PhoneRoute(val dial: Intent?, val call: Intent?)

    @Suppress("DEPRECATION")
    fun hasTelephony(ctx: Context): Boolean {
        val pm = ctx.packageManager
        if (!pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) return false
        if (Build.VERSION.SDK_INT >= 33 && !pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_CALLING)) return false
        val telephony = ctx.getSystemService(TelephonyManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= 35) telephony.isDeviceVoiceCapable else telephony.isVoiceCapable
    }

    fun prefersBluetooth(ctx: Context): Boolean =
        isTeyes() || hasFytPhone(ctx.packageManager) || !hasTelephony(ctx)

    fun bluetoothRoute(ctx: Context, uri: Uri): PhoneRoute? {
        val pm = ctx.packageManager
        // На FYT звонком смартфона управляет штатная Bluetooth-звонилка.
        if (hasFytPhone(pm)) return routeInPackage(pm, uri, FYT_PHONE)
        if (!isTeyes() && !hasTelephony(ctx)) return phoneRoute(ctx, uri)
        return null
    }

    fun bluetoothPhoneLauncher(ctx: Context): Intent? {
        val pm = ctx.packageManager
        return if (hasFytPhone(pm)) pm.getLaunchIntentForPackage(FYT_PHONE) else null
    }

    private fun isTeyes(): Boolean =
        listOf(Build.MANUFACTURER, Build.BRAND, Build.MODEL).any { it.contains("TEYES", ignoreCase = true) }

    private fun hasFytPhone(pm: PackageManager): Boolean {
        val app = try {
            pm.getApplicationInfo(FYT_PHONE, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return false
        }
        return app.enabled && app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    }

    fun phoneRoute(ctx: Context, uri: Uri): PhoneRoute? {
        val pm = ctx.packageManager
        val telecom = ctx.getSystemService(TelecomManager::class.java)
        val systemDialer = if (Build.VERSION.SDK_INT >= 29) phonePackage { telecom?.systemDialerPackage } else null
        if (systemDialer != null) {
            routeInPackage(pm, uri, systemDialer)?.let { return it }
        }

        // Телефон умеет открыть пустую клавиатуру. Действия банка только с tel: сюда не попадут.
        val candidates = pm.queryIntentActivities(Intent(Intent.ACTION_DIAL), SYSTEM_HANDLER)
            .filter { it.activityInfo.exported && it.activityInfo.packageName != ctx.packageName }
            .map { it.activityInfo.packageName }
            .distinct()
        val defaultDialer = phonePackage { telecom?.defaultDialerPackage }
        if (defaultDialer != null && defaultDialer in candidates) {
            routeInPackage(pm, uri, defaultDialer)?.let { return it }
        }
        return candidates.mapNotNull { routeInPackage(pm, uri, it) }.singleOrNull()
    }

    private inline fun phonePackage(query: () -> String?): String? =
        try {
            query()?.takeIf { it.isNotBlank() }
        } catch (_: UnsupportedOperationException) {
            null
        } catch (_: SecurityException) {
            null
        }

    private fun routeInPackage(pm: PackageManager, uri: Uri, pkg: String): PhoneRoute? {
        fun intentFor(action: String): Intent? {
            val intent = Intent(action, uri).setPackage(pkg)
            return intent.takeIf { pm.resolveActivity(it, SYSTEM_HANDLER)?.activityInfo?.exported == true }
        }
        val dial = intentFor(Intent.ACTION_DIAL)
        val call = intentFor(Intent.ACTION_CALL)
        return if (dial != null || call != null) PhoneRoute(dial, call) else null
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
