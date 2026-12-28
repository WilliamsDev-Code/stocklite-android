package com.stocklite.inventario.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.stocklite.inventario.model.CurrencyOption
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var currencyCode: String
        get() = prefs.getString(KEY_CURRENCY_CODE, "PEN") ?: "PEN"
        set(value) {
            val match = CurrencyOption.ALL.firstOrNull { it.code == value } ?: CurrencyOption.ALL.first()
            prefs.edit()
                .putString(KEY_CURRENCY_CODE, match.code)
                .putString(KEY_CURRENCY_SYMBOL, match.symbol)
                .apply()
        }

    val currencySymbol: String
        get() = prefs.getString(KEY_CURRENCY_SYMBOL, "S/") ?: "S/"

    var defaultMinStock: Int
        get() = prefs.getInt(KEY_DEFAULT_MIN_STOCK, 5)
        set(value) = prefs.edit().putInt(KEY_DEFAULT_MIN_STOCK, value.coerceAtLeast(0)).apply()

    var themeMode: Int
        get() = prefs.getInt(KEY_THEME_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        set(value) {
            prefs.edit().putInt(KEY_THEME_MODE, value).apply()
            AppCompatDelegate.setDefaultNightMode(value)
        }

    var initialized: Boolean
        get() = prefs.getBoolean(KEY_INITIALIZED, false)
        set(value) = prefs.edit().putBoolean(KEY_INITIALIZED, value).apply()

    var githubRepo: String
        get() = prefs.getString(KEY_GITHUB_REPO, com.stocklite.inventario.BuildConfig.DEFAULT_GITHUB_REPO)
            ?: com.stocklite.inventario.BuildConfig.DEFAULT_GITHUB_REPO
        set(value) = prefs.edit().putString(KEY_GITHUB_REPO, value.trim()).apply()

    var autoCheckUpdates: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, value).apply()

    var lastUpdateCheck: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, value).apply()

    fun formatMoney(amount: Double): String = formatMoneyWithSymbol(currencySymbol, amount)

    companion object {
        private const val PREFS_NAME = "stocklite_prefs"
        private const val KEY_CURRENCY_CODE = "currency_code"
        private const val KEY_CURRENCY_SYMBOL = "currency_symbol"
        private const val KEY_DEFAULT_MIN_STOCK = "default_min_stock"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_INITIALIZED = "initialized"
        private const val KEY_GITHUB_REPO = "github_repo"
        private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check"

        fun formatMoneyWithSymbol(symbol: String, amount: Double): String {
            val df = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US))
            return "$symbol ${df.format(amount)}"
        }
    }
}
