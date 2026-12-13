package ru.vladimir.shlagbaum

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.PhoneAccountHandle
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

/** Работа с SIM-картами: список карт и выбор, с какой звонить. */
object Sim {
    const val DEFAULT_SLOT = -1

    /** slot — номер слота с нуля (SIM 1 = 0). */
    data class Card(val slot: Int, val subId: Int)

    internal enum class SettingsMode { HIDDEN, CHOOSE, SAVED_UNAVAILABLE }

    internal fun settingsMode(activeSlots: List<Int>, savedSlot: Int): SettingsMode = when {
        activeSlots.size > 1 -> SettingsMode.CHOOSE
        savedSlot >= 0 && savedSlot !in activeSlots -> SettingsMode.SAVED_UNAVAILABLE
        else -> SettingsMode.HIDDEN
    }

    fun hasPermission(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    fun mayHaveMultipleSlots(ctx: Context): Boolean {
        val tel = ctx.getSystemService(TelephonyManager::class.java) ?: return true
        return try {
            val count = if (Build.VERSION.SDK_INT >= 30) tel.activeModemCount else tel.phoneCount
            count > 1
        } catch (_: SecurityException) {
            true
        } catch (_: UnsupportedOperationException) {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun cards(ctx: Context): List<Card> {
        if (!hasPermission(ctx) || !CallApps.hasTelephony(ctx)) return emptyList()
        val sm = ctx.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
        return try {
            (sm.activeSubscriptionInfoList ?: emptyList())
                .filter { it.simSlotIndex >= 0 && (Build.VERSION.SDK_INT < 29 || !it.isOpportunistic) }
                .sortedBy { it.simSlotIndex }
                .map { Card(it.simSlotIndex, it.subscriptionId) }
        } catch (e: SecurityException) {
            emptyList()
        } catch (e: UnsupportedOperationException) {
            emptyList()
        }
    }

    /** Найти «телефонный аккаунт» Android для SIM в нужном слоте. */
    @SuppressLint("MissingPermission")
    fun handleFor(ctx: Context, slot: Int): PhoneAccountHandle? {
        val card = cards(ctx).singleOrNull { it.slot == slot } ?: return null
        val tm = ctx.getSystemService(TelecomManager::class.java) ?: return null
        return try {
            val handles = tm.callCapablePhoneAccounts.orEmpty()
            if (Build.VERSION.SDK_INT >= 30) {
                val tel = ctx.getSystemService(TelephonyManager::class.java) ?: return null
                handles.singleOrNull { tel.getSubscriptionId(it) == card.subId }
            } else {
                handles.singleOrNull {
                    it.id == card.subId.toString() &&
                        tm.getPhoneAccount(it)?.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION) == true
                }
            }
        } catch (e: SecurityException) {
            null
        } catch (e: UnsupportedOperationException) {
            null
        }
    }
}
