package ru.vladimir.shlagbaum

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.text.util.Linkify
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*

/**
 * Экран настроек. Всё сохраняется сразу при изменении — кнопка «Сохранить» не обязательна.
 */
class MainActivity : Activity() {

    private val GREEN = 0xFF2E7D32.toInt()
    private val REQ_SIM = 2
    companion object { const val EXTRA_FROM_PANEL = "from_panel" }

    private val colorViews = Array(Prefs.MAX) { mutableListOf<View>() }
    private val iconViews = Array(Prefs.MAX) { mutableListOf<View>() }
    private val blocks = mutableListOf<View>()
    private val countViews = mutableListOf<TextView>()
    private val simBoxes = mutableListOf<LinearLayout>()

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            Prefs.migrateNumbers(this)
        } catch (_: NumberStorageException) {
            Toast.makeText(this, "Не удалось открыть хранилище номеров", Toast.LENGTH_LONG).show()
        }

        // По значку приложения сразу открываем крупные кнопки, если так настроено
        if (Prefs.startPanel(this) && !intent.getBooleanExtra(EXTRA_FROM_PANEL, false)) {
            startActivity(Intent(this, PanelActivity::class.java))
            finish(); return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(24))
            isFocusableInTouchMode = true
        }
        root.addView(callRouteBlock())
        root.addView(appIconBlock())
        root.addView(countBlock())

        // Режим отображения
        root.addView(header("Что показывать на кнопках"))
        val modes = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        listOf("Названия", "Значки", "Значок и название").forEachIndexed { m, t ->
            modes.addView(RadioButton(this).apply {
                id = 1000 + m; text = t; textSize = 15f
                isChecked = Prefs.mode(this@MainActivity) == m
            })
        }
        modes.setOnCheckedChangeListener { _, id ->
            if (id in 1000..1002) { Prefs.setMode(this, id - 1000); changed() }
        }
        root.addView(modes)
        root.addView(hint("Если у кнопки не выбран значок, на ней будет название."))

        for (i in 0 until Prefs.MAX) root.addView(buttonBlock(i).also { blocks += it })
        showBlocks()

        root.addView(Button(this).apply {
            text = "Добавить виджет: в ряд"
            setOnClickListener { pin(BarrierWidget::class.java) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(24) })
        root.addView(Button(this).apply {
            text = "Добавить виджет: столбиком"
            setOnClickListener { pin(BarrierWidgetColumn::class.java) }
        })
        root.addView(hint("Изменения сохраняются автоматически и сразу появляются на виджете."))
        root.addView(carBlock())
        root.addView(Button(this).apply {
            text = "О приложении"
            setOnClickListener { showAbout() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(20) })

        // Зелёная шапка + прокручиваемые настройки. Отступы под системные панели
        // считаем сами: на Android 15 приложение рисуется на весь экран.
        val header = TextView(this).apply {
            text = getString(R.string.app_name); textSize = 22f
            setTextColor(Color.WHITE); setBackgroundColor(GREEN)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val scroll = ScrollView(this).apply { clipToPadding = false; addView(root) }
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFFAFAFA.toInt())
            addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        setContentView(screen)
        setupSystemBars(screen, header, scroll)
        root.requestFocus()
    }

    private fun buttonBlock(i: Int): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(header("Кнопка ${i + 1}"), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            .apply { topMargin = dp(20) })

        box.addView(label("Название"))
        box.addView(EditText(this).apply {
            setText(Prefs.rawName(this@MainActivity, i))
            hint = "Например: Двор"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(30))
            isSingleLine = true
            addTextChangedListener(watcher(refreshWidgets = true) { Prefs.setName(this@MainActivity, i, it.trim()) })
        })

        box.addView(label("Номер для звонка"))
        box.addView(EditText(this).apply {
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            if (Build.VERSION.SDK_INT >= 30) importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO
            isSaveEnabled = false
            hint = "Введите номер"
            inputType = InputType.TYPE_CLASS_PHONE
            isSingleLine = true
            try {
                setText(Prefs.phone(this@MainActivity, i))
            } catch (_: NumberStorageException) {
                error = "Не удалось прочитать номер. Введите его заново."
            }
            filters = arrayOf(InputFilter.LengthFilter(DialNumber.MAX_INPUT_LENGTH))
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            addTextChangedListener(watcher {
                try {
                    Prefs.setPhone(this@MainActivity, i, it.trim())
                    error = null
                } catch (_: NumberStorageException) {
                    error = "Номер не сохранён. Попробуйте ещё раз."
                }
            })
            setOnFocusChangeListener { _, focused ->
                if (!focused && error == null && text.isNotBlank() && DialNumber.normalize(text.toString()) == null) {
                    error = "Укажите обычный телефонный номер"
                }
            }
        })

        val simBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        simBoxes += simBox
        box.addView(simBox)

        box.addView(label("Цвет"))
        val colors = LinearLayout(this)
        Prefs.COLORS.forEachIndexed { c, col ->
            val sw = View(this).apply {
                setOnClickListener { Prefs.setColor(this@MainActivity, i, c); markColors(i); changed() }
            }
            colorViews[i] += sw
            colors.addView(sw, LinearLayout.LayoutParams(dp(36), dp(36)).apply { rightMargin = dp(10) })
        }
        box.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(colors)
        })
        markColors(i)

        box.addView(label("Значок"))
        var row: LinearLayout? = null
        Prefs.ICONS.forEachIndexed { k, res ->
            if (k % 3 == 0) {
                row = LinearLayout(this).also { box.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
            }
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(6), dp(4), dp(4))
                setOnClickListener { Prefs.setIcon(this@MainActivity, i, k); markIcons(i); changed() }
            }
            val img = ImageView(this).apply {
                setImageResource(if (res != 0) res else R.drawable.ic_none)
                setColorFilter(Color.WHITE)
                setPadding(dp(10), dp(10), dp(10), dp(10))
            }
            cell.addView(img, LinearLayout.LayoutParams(dp(52), dp(52)))
            cell.addView(TextView(this).apply {
                text = Prefs.ICON_NAMES[k]; textSize = 13f; gravity = Gravity.CENTER; maxLines = 1
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            iconViews[i] += cell
            row!!.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        markIcons(i)
        return box
    }

    /** Обвести выбранный цвет. */
    private fun markColors(i: Int) {
        val sel = Prefs.color(this, i)
        colorViews[i].forEachIndexed { c, v ->
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Prefs.COLORS[c])
                if (c == sel) setStroke(dp(4), 0xFF212121.toInt())
            }
        }
    }

    /** Подсветить выбранный значок цветом кнопки. */
    private fun markIcons(i: Int) {
        val sel = Prefs.icon(this, i)
        val col = Prefs.COLORS[Prefs.color(this, i)]
        iconViews[i].forEachIndexed { k, cell ->
            val img = (cell as LinearLayout).getChildAt(0)
            img.background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(if (k == sel) col else 0xFFB0B0B0.toInt())
            }
        }
    }

    private fun changed() {
        for (i in 0 until Prefs.MAX) markIcons(i)
        BarrierWidget.refreshAll(this)
    }

    private fun showAbout() {
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        AlertDialog.Builder(this)
            .setTitle("О приложении")
            .setMessage("Шлагбаум · версия $version\n\nЗвонки по сохранённым номерам с виджета или экрана крупных кнопок.")
            .setPositiveButton("Закрыть", null)
            .setNeutralButton("Политика конфиденциальности") { _, _ ->
                val policy = assets.open("privacy.md").bufferedReader().use { it.readText() }
                    .substringAfter('\n').trim().replace(Regex("(?m)^## "), "")
                val dialog = AlertDialog.Builder(this)
                    .setTitle("Политика конфиденциальности")
                    .setMessage(policy)
                    .setPositiveButton("Закрыть", null)
                    .show()
                dialog.findViewById<TextView>(android.R.id.message)?.let { Linkify.addLinks(it, Linkify.WEB_URLS) }
            }
            .show()
    }

    /** Настройки крупной панели. Вызовы обрабатывает системный телефон. */
    private fun carBlock(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(header("Магнитола и экран с кнопками"), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            .apply { topMargin = dp(28) })

        box.addView(Switch(this).apply {
            text = "При запуске открывать крупные кнопки"; textSize = 15f
            isChecked = Prefs.startPanel(this@MainActivity)
            setOnCheckedChangeListener { _, on -> Prefs.setStartPanel(this@MainActivity, on) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        box.addView(Button(this).apply {
            text = "Открыть экран с кнопками"
            setOnClickListener { startActivity(Intent(this@MainActivity, PanelActivity::class.java)) }
        })

        return box
    }

    private fun callRouteBlock(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(label(getString(R.string.call_route_title)))
        val status = TextView(this).apply {
            textSize = 15f
        }
        val help = hint(getString(R.string.bluetooth_hint))
        fun updateRoute(bluetooth: Boolean) {
            status.setText(if (bluetooth) R.string.bluetooth_phone else R.string.system_phone)
            help.visibility = if (bluetooth) View.VISIBLE else View.GONE
        }
        val bluetooth = Prefs.callViaBluetooth(this)
        if (CallApps.hasTelephony(this)) {
            box.addView(Switch(this).apply {
                setText(R.string.bluetooth_switch)
                textSize = 15f
                isChecked = bluetooth
                setOnCheckedChangeListener { _, on ->
                    Prefs.setCallViaBluetooth(this@MainActivity, on)
                    updateRoute(on)
                    refreshSimChoosers()
                }
            })
        }
        box.addView(status)
        box.addView(help)
        updateRoute(bluetooth)
        return box
    }

    /** Выбор SIM-карты для кнопки. */
    private fun refreshSimChoosers() {
        val bluetooth = Prefs.callViaBluetooth(this)
        simBoxes.forEach { it.visibility = if (bluetooth) View.GONE else View.VISIBLE }
        if (bluetooth) return
        val hasPermission = Sim.hasPermission(this)
        val activeSlots = Sim.cards(this).map { it.slot }.distinct()
        val savedSlots = simBoxes.indices.map { Prefs.sim(this, it) }
        val offerAccess = !hasPermission && (Sim.mayHaveMultipleSlots(this) || savedSlots.any { it >= 0 })
        simBoxes.forEachIndexed { index, box ->
            box.removeAllViews()
            val saved = savedSlots[index]
            when (Sim.settingsMode(activeSlots, saved)) {
                Sim.SettingsMode.HIDDEN -> Unit
                Sim.SettingsMode.CHOOSE -> {
                    box.addView(label(getString(R.string.sim_title)))
                    box.addView(simChoices(index, activeSlots, saved))
                    if (saved >= 0 && saved !in activeSlots) {
                        box.addView(hint(getString(R.string.sim_unavailable, saved + 1)))
                    }
                }
                Sim.SettingsMode.SAVED_UNAVAILABLE -> {
                    box.addView(hint(getString(R.string.sim_unavailable, saved + 1)))
                    box.addView(Button(this).apply {
                        setText(R.string.sim_use_default)
                        setOnClickListener {
                            Prefs.setSim(this@MainActivity, index, Sim.DEFAULT_SLOT)
                            refreshSimChoosers()
                        }
                    })
                }
            }
            if (index == 0 && offerAccess) box.addView(Button(this).apply {
                setText(R.string.sim_access)
                setOnClickListener { explainSimPermission() }
            })
        }
    }

    private fun simChoices(index: Int, activeSlots: List<Int>, saved: Int): RadioGroup {
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val values = (listOf(Sim.DEFAULT_SLOT) + activeSlots).associate { slot ->
            val button = RadioButton(this).apply {
                id = View.generateViewId()
                text = if (slot == Sim.DEFAULT_SLOT) getString(R.string.sim_default)
                    else getString(R.string.sim_slot, slot + 1)
                textSize = 15f
            }
            group.addView(button)
            button.id to slot
        }
        group.check(values.entries.firstOrNull { it.value == saved }?.key ?: View.NO_ID)
        group.setOnCheckedChangeListener { _, id ->
            val slot = values[id] ?: return@setOnCheckedChangeListener
            Prefs.setSim(this, index, slot)
            if (saved >= 0 && saved !in activeSlots) refreshSimChoosers()
        }
        return group
    }

    private fun explainSimPermission() {
        val canRequest = !Prefs.simPermissionAsked(this) ||
            shouldShowRequestPermissionRationale(Manifest.permission.READ_PHONE_STATE)
        AlertDialog.Builder(this)
            .setTitle("Выбор SIM-карты")
            .setMessage("Разрешение позволяет увидеть активные SIM-карты и выбрать линию для кнопки. Если для кнопки не выбрана отдельная SIM, линию определяет Android.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton(if (canRequest) "Разрешить" else "Настройки Android") { _, _ ->
                if (canRequest) {
                    Prefs.markSimPermissionAsked(this)
                    requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), REQ_SIM)
                } else {
                    val settings = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null))
                    if (!CallApps.launch(this, settings)) {
                        Toast.makeText(this, "Откройте разрешения приложения в настройках Android",
                            Toast.LENGTH_LONG).show()
                    }
                }
            }
            .show()
    }

    override fun onResume() {
        super.onResume()
        refreshSimChoosers()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == REQ_SIM) refreshSimChoosers()
    }

    /** Выбор количества кнопок: ряд «1 2 3 4 5 6». */
    private fun countBlock(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(header("Количество кнопок"), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            .apply { topMargin = dp(16) })
        val row = LinearLayout(this)
        for (n in 1..Prefs.MAX) {
            val tv = TextView(this).apply {
                text = n.toString(); textSize = 18f; gravity = Gravity.CENTER
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setOnClickListener {
                    Prefs.setCount(this@MainActivity, n); markCount(); showBlocks(); changed()
                }
            }
            countViews += tv
            row.addView(tv, LinearLayout.LayoutParams(0, dp(46), 1f).apply { rightMargin = dp(6) })
        }
        box.addView(row)
        box.addView(hint("Для 4–6 кнопок виджет удобнее растянуть: зажмите его и потяните за край."))
        markCount()
        return box
    }

    private fun markCount() {
        val sel = Prefs.count(this)
        countViews.forEachIndexed { k, tv ->
            val on = k + 1 == sel
            tv.setTextColor(if (on) Color.WHITE else 0xFF424242.toInt())
            tv.background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                if (on) setColor(GREEN) else { setColor(Color.TRANSPARENT); setStroke(dp(1), 0xFFBDBDBD.toInt()) }
            }
        }
    }

    /** Показать настройки только для включённых кнопок. */
    private fun showBlocks() {
        val n = Prefs.count(this)
        blocks.forEachIndexed { i, b -> b.visibility = if (i < n) View.VISIBLE else View.GONE }
    }

    /** Выбор значка приложения: включаем один ярлык и выключаем другой. */
    private val iconChoices = mutableListOf<View>()
    private val aliases = arrayOf(".IconGreen", ".IconCall")

    private fun appIconBlock(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(header("Значок приложения"))
        val row = LinearLayout(this)
        listOf(R.mipmap.ic_launcher to "Шлагбаум", R.mipmap.ic_launcher_call to "Звонок")
            .forEachIndexed { k, (res, t) ->
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(8), dp(8), dp(8), dp(6))
                    setOnClickListener { setAppIcon(k) }
                }
                cell.addView(ImageView(this).apply { setImageResource(res) },
                    LinearLayout.LayoutParams(dp(64), dp(64)))
                cell.addView(TextView(this).apply { text = t; textSize = 13f; gravity = Gravity.CENTER })
                iconChoices += cell
                row.addView(cell, LinearLayout.LayoutParams(dp(110), WRAP_CONTENT).apply { rightMargin = dp(12) })
            }
        box.addView(row)
        box.addView(hint("После смены значка ярлык на рабочем столе может пропасть на несколько секунд — " +
            "если не появится, найдите «Шлагбаум» в списке приложений."))
        markAppIcon()
        return box
    }

    private fun currentAppIcon(): Int {
        val st = packageManager.getComponentEnabledSetting(ComponentName(this, packageName + aliases[1]))
        return if (st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) 1 else 0
    }

    private fun setAppIcon(k: Int) {
        if (k == currentAppIcon()) return
        packageManager.setComponentEnabledSetting(
            ComponentName(this, packageName + aliases[k]),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        packageManager.setComponentEnabledSetting(
            ComponentName(this, packageName + aliases[1 - k]),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        markAppIcon()
        Toast.makeText(this, "Значок приложения изменён", Toast.LENGTH_SHORT).show()
    }

    private fun markAppIcon() {
        val sel = currentAppIcon()
        iconChoices.forEachIndexed { k, v ->
            v.background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                if (k == sel) { setColor(0xFFE8F5E9.toInt()); setStroke(dp(2), GREEN) }
                else setColor(Color.TRANSPARENT)
            }
        }
    }

    /** Отступы под строку состояния, панель навигации и клавиатуру. */
    private fun setupSystemBars(screen: View, header: TextView, scroll: View) {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
            // Белые значки строки состояния на зелёной шапке, тёмные — внизу
            window.insetsController?.setSystemBarsAppearance(
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        } else {
            window.statusBarColor = GREEN
        }
        screen.setOnApplyWindowInsetsListener { _, ins ->
            var top = 0; var bottom = 0; var left = 0; var right = 0
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = ins.getInsets(WindowInsets.Type.ime())
                top = bars.top; left = bars.left; right = bars.right
                bottom = maxOf(bars.bottom, ime.bottom)
            }
            header.setPadding(dp(20) + left, top + dp(14), dp(20) + right, dp(14))
            scroll.setPadding(left, 0, right, bottom)
            ins
        }
        screen.requestApplyInsets()
    }

    private fun pin(cls: Class<*>) {
        val mgr = AppWidgetManager.getInstance(this)
        val requested = try {
            mgr.isRequestPinAppWidgetSupported && mgr.requestPinAppWidget(ComponentName(this, cls), null, null)
        } catch (_: IllegalStateException) {
            false
        }
        if (!requested) {
            Toast.makeText(this,
                "Добавьте вручную: долгое нажатие на рабочий стол → Виджеты → Шлагбаум",
                Toast.LENGTH_LONG).show()
        }
    }

    override fun onPause() {
        super.onPause()
        BarrierWidget.refreshAll(this)
    }

    private fun watcher(refreshWidgets: Boolean = false, onChange: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) {
            onChange(s?.toString().orEmpty())
            if (refreshWidgets) BarrierWidget.refreshAll(this@MainActivity)
        }
    }

    private fun header(t: String) = TextView(this).apply {
        text = t; textSize = 18f; setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(8), 0, dp(4))
    }
    private fun label(t: String) = TextView(this).apply {
        text = t; textSize = 13f; setPadding(0, dp(10), 0, dp(2)); setTextColor(0xFF616161.toInt())
    }
    private fun hint(t: String) = TextView(this).apply {
        text = t; textSize = 12f; setTextColor(0xFF757575.toInt()); setPadding(0, dp(4), 0, 0)
    }
}
