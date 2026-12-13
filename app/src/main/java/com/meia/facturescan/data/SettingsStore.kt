package com.meia.facturescan.data

import android.content.Context
import android.content.SharedPreferences

/** Paramètres mémorisés localement (EF-01) : classeur, feuille, journal (EF-08). */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("facturescan", Context.MODE_PRIVATE)

    var accountName: String
        get() = prefs.getString("accountName", "") ?: ""
        set(v) = prefs.edit().putString("accountName", v).apply()

    var workbookId: String
        get() = prefs.getString("workbookId", "") ?: ""
        set(v) = prefs.edit().putString("workbookId", v).apply()

    var workbookName: String
        get() = prefs.getString("workbookName", "") ?: ""
        set(v) = prefs.edit().putString("workbookName", v).apply()

    var sheetName: String
        get() = prefs.getString("sheetName", "Factures") ?: "Factures"
        set(v) = prefs.edit().putString("sheetName", v).apply()

    fun isConfigured(): Boolean = workbookId.isNotBlank() && accountName.isNotBlank()

    fun reset() = prefs.edit().clear().apply()

    fun log(entry: String) {
        val stamp = java.time.LocalDateTime.now().toString()
        prefs.edit().putString("journal", "$stamp | $entry\n" + journal()).apply()
    }

    fun journal(): String = prefs.getString("journal", "") ?: ""
}
