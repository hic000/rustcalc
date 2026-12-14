package com.hic000.ebcedcalc

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * The phone's own formulas, stored as desktop-schema JSON in
 * SharedPreferences and handed to the Rust core on every call. Bumped
 * [revision] lets screens recompose after a save or delete.
 */
object CustomFormulas {
    private var prefs: SharedPreferences? = null

    var items by mutableStateOf<List<String>>(emptyList())
        private set
    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        if (prefs != null) {
            return
        }
        val store = context.getSharedPreferences("rustcalc-custom-formulas", Context.MODE_PRIVATE)
        prefs = store
        items = try {
            val array = JSONArray(store.getString("items", "[]"))
            // toString() yields the object JSON whether the entry was stored
            // as an object (current) or as a quoted string (first version).
            List(array.length()) { array.opt(it)?.toString() ?: "" }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * All custom formulas as one JSON array of objects, as the Rust bridge
     * expects (items themselves are JSON strings, so wrap each as an object).
     */
    fun json(): String {
        val array = JSONArray()
        items.forEach { item ->
            try {
                array.put(JSONObject(item))
            } catch (e: Exception) {
                array.put(item)
            }
        }
        return array.toString()
    }

    fun get(id: String): String? = items.firstOrNull { idOf(it) == id }

    fun newId(): String = "custom-" + System.currentTimeMillis()

    fun upsert(formulaJson: String) {
        val id = idOf(formulaJson)
        items = items.filterNot { idOf(it) == id } + formulaJson
        save()
    }

    fun delete(id: String) {
        items = items.filterNot { idOf(it) == id }
        save()
    }

    private fun idOf(formulaJson: String): String = try {
        JSONObject(formulaJson).optString("id")
    } catch (e: Exception) {
        ""
    }

    private fun save() {
        prefs?.edit()?.putString("items", json())?.apply()
        revision++
    }
}
