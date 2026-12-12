package com.hydro.reedance.data

import android.content.Context
import android.content.SharedPreferences

/** SharedPreferences `reeview_progress` (REEVIEW_ANDROID_FA.md §11). */
internal class ReeViewProgressStore(context: Context) : ReeViewKeyValue {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("reeview_progress", Context.MODE_PRIVATE)
    val progress = ReeViewProgress(this)
    override fun stringSet(key: String): Set<String> = prefs.getStringSet(key, null)?.toSet() ?: emptySet()
    override fun string(key: String): String? = prefs.getString(key, null)
    override fun putStringSet(key: String, value: Set<String>) { prefs.edit().putStringSet(key, HashSet(value)).apply() }
    override fun putString(key: String, value: String) { prefs.edit().putString(key, value).apply() }
    override fun remove(keys: Collection<String>) {
        val editor = prefs.edit()
        for(key in keys) editor.remove(key)
        editor.apply()
    }
    override fun keys(): Set<String> = prefs.all.keys
}
