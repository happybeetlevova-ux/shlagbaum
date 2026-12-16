package ru.vladimir.shlagbaum

import android.content.Context

/** Настройки кнопок (до 6): название, номер, цвет, значок + количество и режим отображения. */
object Prefs {
    /** Сколько кнопок можно включить максимум. */
    const val MAX = 6
    private const val FILE = "barriers"

    /** Палитра цветов кнопок. */
    val COLORS = intArrayOf(
        0xFF2E7D32.toInt(), // зелёный
        0xFF1565C0.toInt(), // синий
        0xFFEF6C00.toInt(), // оранжевый
        0xFFC62828.toInt(), // красный
        0xFF6A1B9A.toInt(), // фиолетовый
        0xFF455A64.toInt()  // серый
    )

    /** Значки: ресурс и подпись. Индекс 0 — «без значка». */
    val ICONS = intArrayOf(0, R.drawable.ic_yard, R.drawable.ic_parking, R.drawable.ic_school,
        R.drawable.ic_work, R.drawable.ic_barrier)
    val ICON_NAMES = arrayOf("Нет", "Двор", "Парковка", "Школа", "Работа", "Шлагбаум")

    const val MODE_TEXT = 0
    const val MODE_ICON = 1
    const val MODE_BOTH = 2

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Название, введённое пользователем (может быть пустым). */
    fun rawName(ctx: Context, i: Int): String {
        val v = sp(ctx).getString("name_$i", "") ?: ""
        // Старые версии сохраняли подстановку «Шлагбаум N» — считаем её пустой
        return if (v == "Шлагбаум ${i + 1}") "" else v
    }

    /** Подпись на кнопке: своё название → название значка → «Шлагбаум N». */
    fun name(ctx: Context, i: Int): String {
        val n = rawName(ctx, i)
        if (n.isNotBlank()) return n
        val ic = icon(ctx, i)
        return if (ic > 0) ICON_NAMES[ic] else "Шлагбаум ${i + 1}"
    }

    @Synchronized
    fun migrateNumbers(ctx: Context) {
        val settings = sp(ctx)
        val legacy = (0 until MAX).filter { settings.contains("phone_$it") }
        if (legacy.isEmpty()) return
        val update = settings.edit()
        for (i in legacy) {
            val field = "encrypted_phone_$i"
            val number = settings.getString("phone_$i", "").orEmpty()
            if (number.isNotBlank() && !settings.contains(field)) {
                update.putString(field, NumberVault.encrypt(field, number))
            }
            update.remove("phone_$i")
        }
        if (!update.commit()) throw NumberStorageException()
    }

    @Synchronized
    fun phone(ctx: Context, i: Int): String {
        migrateNumbers(ctx)
        val field = "encrypted_phone_$i"
        val value = sp(ctx).getString(field, null) ?: return ""
        return NumberVault.decrypt(field, value)
    }

    fun color(ctx: Context, i: Int): Int =
        sp(ctx).getInt("color_$i", i % COLORS.size).takeIf { it in COLORS.indices } ?: i % COLORS.size
    fun icon(ctx: Context, i: Int): Int = sp(ctx).getInt("icon_$i", 0).coerceIn(ICONS.indices)
    /** С какой SIM звонить: Android выбирает SIM сам либо используется номер слота с нуля. */
    fun sim(ctx: Context, i: Int): Int = sp(ctx).getInt("sim_$i", Sim.DEFAULT_SLOT)
    fun setSim(ctx: Context, i: Int, v: Int) = sp(ctx).edit().putInt("sim_$i", v).apply()

    fun callViaBluetooth(ctx: Context): Boolean =
        !CallApps.hasTelephony(ctx) || sp(ctx).getBoolean("call_via_bluetooth", CallApps.prefersBluetooth(ctx))
    fun setCallViaBluetooth(ctx: Context, enabled: Boolean) =
        sp(ctx).edit().putBoolean("call_via_bluetooth", enabled).apply()

    /** Открывать экран с кнопками при запуске. На магнитоле — по умолчанию да. */
    fun startPanel(ctx: Context): Boolean =
        sp(ctx).getBoolean("start_panel", CallApps.prefersBluetooth(ctx))
    fun setStartPanel(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("start_panel", v).apply()

    fun callPermissionAsked(ctx: Context): Boolean = sp(ctx).getBoolean("asked_call_permission", false)
    fun markCallPermissionAsked(ctx: Context) = sp(ctx).edit().putBoolean("asked_call_permission", true).apply()
    fun simPermissionAsked(ctx: Context): Boolean = sp(ctx).getBoolean("asked_sim_permission", false)
    fun markSimPermissionAsked(ctx: Context) = sp(ctx).edit().putBoolean("asked_sim_permission", true).apply()

    fun mode(ctx: Context): Int = sp(ctx).getInt("mode", MODE_TEXT).coerceIn(MODE_TEXT, MODE_BOTH)
    /** Сколько кнопок показывать на виджете (1–6, по умолчанию 3). */
    fun count(ctx: Context): Int = sp(ctx).getInt("count", 3).coerceIn(1, MAX)

    fun setName(ctx: Context, i: Int, v: String) = sp(ctx).edit().putString("name_$i", v).apply()
    @Synchronized
    fun setPhone(ctx: Context, i: Int, value: String) {
        val field = "encrypted_phone_$i"
        val update = sp(ctx).edit().remove("phone_$i")
        if (value.isBlank()) update.remove(field)
        else update.putString(field, NumberVault.encrypt(field, value))
        update.apply()
    }
    fun setColor(ctx: Context, i: Int, v: Int) = sp(ctx).edit().putInt("color_$i", v).apply()
    fun setIcon(ctx: Context, i: Int, v: Int) = sp(ctx).edit().putInt("icon_$i", v).apply()
    fun setMode(ctx: Context, v: Int) = sp(ctx).edit().putInt("mode", v).apply()
    fun setCount(ctx: Context, v: Int) = sp(ctx).edit().putInt("count", v.coerceIn(1, MAX)).apply()
}
