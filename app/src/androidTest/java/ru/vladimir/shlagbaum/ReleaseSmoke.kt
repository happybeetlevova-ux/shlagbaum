package ru.vladimir.shlagbaum

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/** Запускается только на чистом эмуляторе CI. Исходящих вызовов не делает. */
class ReleaseSmoke : Instrumentation() {
    private var landscapeOnly = false

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        landscapeOnly = arguments?.getString("mode") == "landscape"
        start()
    }

    override fun onStart() {
        try {
            if (landscapeOnly) runLandscapeCheck() else runChecks()
            finish(Activity.RESULT_OK, Bundle().apply { putString("stream", "RELEASE_SMOKE_OK") })
        } catch (failure: Throwable) {
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("stream", failure.stackTraceToString()) })
        }
    }

    private fun runChecks() {
        val ctx = targetContext
        val prefs = ctx.getSharedPreferences("barriers", Context.MODE_PRIVATE)
        check(prefs.all.isEmpty()) { "Для теста требуется чистая установка" }
        val sample = "+1 (202) 555-0138"
        val testHandler = context.packageName
        check(prefs.edit().putString("phone_0", sample).putString("phone_5", sample).putInt("sim_1", 1)
            .putString("call_app", testHandler).commit())
        Prefs.setStartPanel(ctx, false)
        val main = startActivitySync(Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(ctx.packageName, ctx.packageName + ".IconGreen"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitForIdleSync()
        check(Prefs.phone(ctx, 0) == sample && Prefs.phone(ctx, 5) == sample) { "Миграция 1.8" }
        check(!prefs.contains("phone_0") && !prefs.contains("phone_5")) { "Старые ключи удалены" }
        check(prefs.getString("encrypted_phone_0", null) != null)
        check(prefs.getString("encrypted_phone_0", null) != prefs.getString("encrypted_phone_5", null))
        check(prefs.all.values.none { it == sample }) { "Номер хранится в зашифрованном виде" }
        val encryptedFirst = prefs.getString("encrypted_phone_0", null)
        check(prefs.edit().putString("encrypted_phone_5", encryptedFirst).commit())
        check(runCatching { Prefs.phone(ctx, 5) }.exceptionOrNull() is NumberStorageException)
        check(ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED)
        check(ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED)
        Prefs.setPhone(ctx, 5, "")
        check(Prefs.phone(ctx, 5).isEmpty() && !prefs.contains("encrypted_phone_5"))

        val uri = Uri.fromParts("tel", "+12025550138", null)
        val allHandlers = ctx.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_DIAL, uri), PackageManager.MATCH_DEFAULT_ONLY)
        check(allHandlers.any { it.activityInfo.packageName == testHandler }) {
            "Видимый тестовый обработчик tel: не зарегистрирован"
        }
        val dial = checkNotNull(CallApps.phoneRoute(ctx, uri)?.dial) { "Не найден системный телефон" }
        check(dial.`package` != null && dial.`package` != testHandler)
        check(dial.action == Intent.ACTION_DIAL && dial.data == uri)
        runOnMainSync {
            val settings = main.window.decorView
            check(findLabel(settings, "Через какое приложение звонить") == null)
            check(findLabel(settings, ctx.getString(R.string.call_route_title)) != null)
            check(findLabel(settings, ctx.getString(R.string.system_phone)) != null)
            check(findLabel(settings, ctx.getString(R.string.sim_title)) == null)
            check(findLabel(settings, ctx.getString(R.string.sim_unavailable, 2)) != null)
            check(Prefs.sim(ctx, 1) == 1) { "Недоступную SIM нельзя переключать автоматически" }
            val reset = checkNotNull(findLabel(settings, ctx.getString(R.string.sim_use_default)))
            check(reset.performClick())
            check(Prefs.sim(ctx, 1) == Sim.DEFAULT_SLOT)
            check(findLabel(settings, ctx.getString(R.string.sim_unavailable, 2)) == null)
        }

        assertText("Количество кнопок")
        screenshot("01-settings")
        val call = launch(CallActivity::class.java, CallActivity.EXTRA_INDEX, 0)
        assertText("Прямой звонок")
        assertText("Открыть номер")
        check(ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED)
        runOnMainSync { call.finish() }

        // Повторяем настройку с фото: в кнопке сохранена SIM, которую устройство не видит.
        // Без READ_PHONE_STATE вызов с заданным слотом блокируется до TelecomManager.
        Prefs.setPhone(ctx, 1, sample)
        Prefs.setSim(ctx, 1, 0)
        uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.CALL_PHONE)
        val unavailableSim = launch(CallActivity::class.java, CallActivity.EXTRA_INDEX, 1)
        assertText("SIM 1 недоступна")
        runOnMainSync { unavailableSim.finish() }

        checkOnMain {
            val settings = main.window.decorView
            val bluetooth = checkNotNull(findLabel(settings, ctx.getString(R.string.bluetooth_switch)))
            bluetooth.performClick()
            check(Prefs.callViaBluetooth(ctx))
            check(findLabel(settings, ctx.getString(R.string.sim_unavailable, 1))?.isShown != true)
        }
        val bluetoothCall = launch(CallActivity::class.java, CallActivity.EXTRA_INDEX, 1)
        assertText(ctx.getString(R.string.bluetooth_unavailable))
        check(Prefs.sim(ctx, 1) == 0) { "Режим Bluetooth не должен менять настройку SIM" }
        runOnMainSync { bluetoothCall.finish() }
        checkOnMain {
            val settings = main.window.decorView
            val bluetooth = checkNotNull(findLabel(settings, ctx.getString(R.string.bluetooth_switch)))
            bluetooth.performClick()
            check(!Prefs.callViaBluetooth(ctx))
            check(findLabel(settings, ctx.getString(R.string.sim_unavailable, 1))?.isShown == true)
        }

        runOnMainSync {
            val about = findLabel(main.window.decorView, "О приложении")
            check(about != null && about.performClick()) { "Действие «О приложении» отсутствует" }
        }
        assertText("О приложении")
        assertText("Политика конфиденциальности")
        screenshot("03-about")
        clickText("Политика конфиденциальности")
        assertText("Android Keystore")
        clickText("Закрыть")
        assertText("Android Keystore", visible = false)
        runOnMainSync { main.finish() }

        Prefs.setCount(ctx, 4)
        Prefs.setName(ctx, 0, "Двор")
        Prefs.setName(ctx, 1, "Парковка")
        Prefs.setName(ctx, 2, "Работа")
        Prefs.setName(ctx, 3, "Шлагбаум")
        Prefs.setIcon(ctx, 0, 1)
        Prefs.setIcon(ctx, 1, 2)
        Prefs.setIcon(ctx, 2, 4)
        Prefs.setIcon(ctx, 3, 5)
        Prefs.setMode(ctx, Prefs.MODE_BOTH)
        val panel = launch(PanelActivity::class.java)
        assertText("Парковка")
        waitForIdleSync()
        runOnMainSync {
            for (name in listOf("Парковка", "Шлагбаум")) {
                val label = checkNotNull(findLabel(panel.window.decorView, name, requireAutoSize = true))
                val textLayout = checkNotNull(label.layout)
                check(textLayout.lineCount == 1 && textLayout.getEllipsisCount(0) == 0) {
                    "Подпись не помещается на узкой панели: $name"
                }
            }
        }
        screenshot("02-panel")

        checkWidgets(ctx)
    }

    private fun runLandscapeCheck() {
        val panel = launch(PanelActivity::class.java)
        assertText("Парковка")
        waitForIdleSync()
        runOnMainSync {
            val config = panel.resources.configuration
            check(config.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                "Ожидался альбомный экран, получен ${config.screenWidthDp}×${config.screenHeightDp} dp"
            }
        }
        screenshot("04-panel-landscape")
    }

    private fun checkWidgets(ctx: Context) {
        runOnMainSync {
            for (layout in listOf(R.layout.widget, R.layout.widget_column)) {
                val views = BarrierWidget.buildViews(ctx, layout).apply(ctx, FrameLayout(ctx))
                val first = views.findViewById<View>(R.id.btn1)
                check(first.hasOnClickListeners())
                check(first.contentDescription == "Двор")
                check(views.findViewById<View>(R.id.btn4).visibility == View.VISIBLE)
                check(views.findViewById<View>(R.id.btn5).visibility == View.GONE)
            }
        }
    }

    private fun launch(cls: Class<out Activity>, key: String = "", value: Int = 0): Activity {
        val intent = Intent(targetContext, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (key.isNotEmpty()) intent.putExtra(key, value)
        return startActivitySync(intent)
    }

    private fun checkOnMain(checks: () -> Unit) {
        val result = AtomicReference<Result<Unit>>()
        runOnMainSync { result.set(runCatching(checks)) }
        result.get().getOrThrow()
    }

    private fun findLabel(view: View, text: String, requireAutoSize: Boolean = false): TextView? {
        if (view is TextView && view.text.toString().equals(text, ignoreCase = true) &&
            (!requireAutoSize || view.autoSizeTextType == TextView.AUTO_SIZE_TEXT_TYPE_UNIFORM)) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findLabel(view.getChildAt(index), text, requireAutoSize)?.let { return it }
            }
        }
        return null
    }

    private fun clickText(text: String) {
        val node = uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText(text).first {
            it.isClickable && it.text?.toString().equals(text, ignoreCase = true)
        }
        check(node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) {
            "Не удалось нажать кнопку $text"
        }
    }

    private fun assertText(text: String, visible: Boolean = true) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) {
            waitForIdleSync()
            val root = uiAutomation.rootInActiveWindow
            if (root != null && root.findAccessibilityNodeInfosByText(text).isNotEmpty() == visible) return
            SystemClock.sleep(150)
        }
        error("Видимость текста «$text» не соответствует ожидаемой")
    }

    private fun screenshot(name: String) {
        waitForIdleSync()
        SystemClock.sleep(400)
        val bitmap = checkNotNull(uiAutomation.takeScreenshot())
        File(targetContext.filesDir, "$name.png").outputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        bitmap.recycle()
    }
}
