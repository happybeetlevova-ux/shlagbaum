package ru.vladimir.shlagbaum

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import java.io.File

/** Запускается только на чистом эмуляторе CI. Исходящих вызовов не делает. */
class ReleaseSmoke : Instrumentation() {

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        try {
            runChecks()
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
        check(prefs.edit().putString("phone_0", sample).putString("phone_5", sample).commit())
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

        assertText("Количество кнопок")
        screenshot("01-settings")
        val call = launch(CallActivity::class.java, CallActivity.EXTRA_INDEX, 0)
        assertText("Прямой звонок")
        check(ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED)
        runOnMainSync { call.finish() }

        runOnMainSync {
            val about = findLabel(main.window.decorView, "О приложении")
            check(about != null && about.performClick()) { "Действие «О приложении» отсутствует" }
        }
        assertText("О приложении")
        assertText("Политика конфиденциальности")
        screenshot("03-about")
        val privacy = uiAutomation.rootInActiveWindow.findAccessibilityNodeInfosByText("Политика конфиденциальности")
            .first { it.text?.toString()?.equals("Политика конфиденциальности", ignoreCase = true) == true }
        check(privacy.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
        assertText("Android Keystore")
        uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)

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
        assertText("Настройки")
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
        runOnMainSync { panel.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        val deadline = SystemClock.uptimeMillis() + 15_000
        var landscape = false
        while (!landscape && SystemClock.uptimeMillis() < deadline) {
            runOnMainSync {
                landscape = panel.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            }
            if (!landscape) SystemClock.sleep(150)
        }
        check(landscape) { "Эмулятор не перешёл в альбомную ориентацию" }
        assertText("Настройки")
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

    private fun assertText(text: String) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (SystemClock.uptimeMillis() < deadline) {
            waitForIdleSync()
            val root = uiAutomation.rootInActiveWindow
            if (root?.findAccessibilityNodeInfosByText(text).orEmpty().isNotEmpty()) return
            SystemClock.sleep(150)
        }
        error("Нет текста на экране: $text")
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
