package ru.vladimir.shlagbaum

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.widget.Toast

/** Открывает номер только после нажатия кнопки панели или системного виджета. */
class CallActivity : Activity() {

    private var requestingCall = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestingCall = savedInstanceState?.getBoolean("requestingCall") == true
        if (!requestingCall) route()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("requestingCall", requestingCall)
        super.onSaveInstanceState(outState)
    }

    private fun route() {
        val index = intent.getIntExtra(EXTRA_INDEX, -1)
        if (index !in 0 until Prefs.count(this)) {
            done("Эта кнопка отключена")
            return
        }
        val raw = try {
            Prefs.phone(this, index)
        } catch (_: NumberStorageException) {
            openSettings("Не удалось прочитать номер. Введите его заново в настройках.")
            return
        }
        val number = DialNumber.normalize(raw)
        if (number == null || isEmergency(number)) {
            openSettings(if (raw.isBlank()) "Сначала укажите номер шлагбаума"
                else "Укажите обычный телефонный номер шлагбаума")
            return
        }

        val uri = Uri.fromParts("tel", number, null)
        if (Prefs.callViaBluetooth(this)) {
            callViaBluetooth(uri)
            return
        }
        val dial = CallApps.phoneRoute(this, uri)?.dial
        if (!hasCallPermission()) {
            explainPermission(dial)
            return
        }

        val slot = Prefs.sim(this, index)
        val account = if (slot >= 0) Sim.handleFor(this, slot) else null
        if (slot >= 0 && account == null) {
            offerManual("SIM ${slot + 1} недоступна", "Проверьте выбранную SIM и разрешение в настройках.", dial)
            return
        }
        val extras = Bundle().apply {
            if (account != null) putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account)
        }
        if (placeCall(uri, extras)) finish()
        else offerManual("Не удалось начать звонок", "Проверьте, доступны ли исходящие звонки.", dial)
    }

    private fun callViaBluetooth(uri: Uri) {
        val phone = CallApps.bluetoothRoute(this, uri)
        val call = phone?.call
        val dial = phone?.dial
        when {
            call != null && hasCallPermission() && CallApps.launch(this, call) -> finish()
            call != null && !hasCallPermission() -> explainPermission(dial)
            dial != null && CallApps.launch(this, dial) -> finish()
            else -> {
                val launcher = CallApps.bluetoothPhoneLauncher(this)
                AlertDialog.Builder(this)
                    .setTitle(R.string.bluetooth_unavailable)
                    .setMessage(if (launcher == null) R.string.bluetooth_no_handler else R.string.bluetooth_manual)
                    .setPositiveButton("Настройки") { _, _ -> openSettings() }
                    .setNegativeButton("Отмена") { _, _ -> finish() }
                    .setOnCancelListener { finish() }
                    .also { if (launcher != null) {
                        it.setNeutralButton(R.string.bluetooth_open_phone) { _, _ -> openDialer(launcher) }
                    } }
                    .show()
            }
        }
    }

    private fun hasCallPermission() =
        checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun placeCall(uri: Uri, extras: Bundle): Boolean {
        val telecom = getSystemService(TelecomManager::class.java) ?: return false
        return try {
            telecom.placeCall(uri, extras)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: UnsupportedOperationException) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun isEmergency(number: String): Boolean {
        if (number.removePrefix("+") in setOf("112", "911")) return true
        return if (Build.VERSION.SDK_INT >= 29) {
            try {
                getSystemService(TelephonyManager::class.java)?.isEmergencyNumber(number) == true
            } catch (_: UnsupportedOperationException) {
                false
            } catch (_: SecurityException) {
                false
            }
        } else {
            PhoneNumberUtils.isLocalEmergencyNumber(this, number)
        }
    }

    private fun explainPermission(dial: Intent?) {
        val canRequest = !Prefs.callPermissionAsked(this) ||
            shouldShowRequestPermissionRationale(Manifest.permission.CALL_PHONE)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Прямой звонок")
            .setMessage("Разрешение «Телефон» нужно, чтобы звонить по нажатию на кнопку. В приложении телефона можно подтвердить вызов вручную.")
            .setNegativeButton("Отмена") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .setPositiveButton(if (canRequest) "Разрешить" else "Настройки Android") { _, _ ->
                if (canRequest) {
                    requestingCall = true
                    Prefs.markCallPermissionAsked(this)
                    requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), REQUEST_CALL)
                } else {
                    val settings = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null))
                    if (CallApps.launch(this, settings)) finish()
                    else done("Откройте разрешения приложения в настройках Android")
                }
            }
        if (dial != null) dialog.setNeutralButton("Открыть номер") { _, _ -> openDialer(dial) }
        dialog.show()
    }

    private fun offerManual(title: String, message: String, dial: Intent?) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton("Отмена") { _, _ -> finish() }
            .setPositiveButton("Настройки") { _, _ -> openSettings() }
            .also { if (dial != null) it.setNeutralButton("Открыть номер") { _, _ -> openDialer(dial) } }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun openDialer(intent: Intent) {
        if (CallApps.launch(this, intent)) finish()
        else done("Приложение для набора номера недоступно")
    }

    private fun openSettings(message: String? = null) {
        startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_FROM_PANEL, true))
        done(message)
    }

    private fun done(message: String? = null) {
        if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (code != REQUEST_CALL || !requestingCall) return
        requestingCall = false
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) route()
        else done("Разрешение не выдано. Для ручного набора нажмите кнопку и выберите «Открыть номер».")
    }

    companion object {
        const val EXTRA_INDEX = "index"
        private const val REQUEST_CALL = 1
    }
}
