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

    /** slot — номер слота с нуля (SIM 1 = 0). */
    data class Card(val slot: Int, val subId: Int, val label: String)

    fun hasPermission(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun cards(ctx: Context): List<Card> {
        if (!hasPermission(ctx) || !CallApps.hasTelephony(ctx)) return emptyList()
        val sm = ctx.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
        return try {
            (sm.activeSubscriptionInfoList ?: emptyList())
                .filter { it.simSlotIndex >= 0 && (Build.VERSION.SDK_INT < 29 || !it.isOpportunistic) }
                .sortedBy { it.simSlotIndex }
                .map {
                    val op = (it.carrierName ?: it.displayName ?: "").toString().trim()
                    Card(it.simSlotIndex, it.subscriptionId,
                        "SIM ${it.simSlotIndex + 1}" + if (op.isNotEmpty()) " · $op" else "")
                }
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
