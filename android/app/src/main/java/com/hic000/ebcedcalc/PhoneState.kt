package com.hic000.ebcedcalc

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

/**
 * The phone's shared calculator state: named variables, `ans`, `mem` and the
 * angle unit, persisted in SharedPreferences and passed to the Rust core as
 * JSON on every call, so all screens evaluate against the same notebook.
 */
object PhoneState {
    private var prefs: SharedPreferences? = null

    var vars by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var ans by mutableStateOf("")
        private set
    var mem by mutableStateOf("")
        private set
    var deg by mutableStateOf(true)
        private set

    fun init(context: Context) {
        if (prefs != null) {
            return
        }
        val store = context.getSharedPreferences("rustcalc-state", Context.MODE_PRIVATE)
        prefs = store
        val varsJson = store.getString("vars", null)
        if (varsJson != null) {
            val obj = JSONObject(varsJson)
            vars = obj.keys().asSequence().associateWith { obj.optString(it) }
        }
        ans = store.getString("ans", "") ?: ""
        mem = store.getString("mem", "") ?: ""
        deg = store.getBoolean("deg", true)
    }

    /** The state as the JSON object the Rust bridge expects. */
    fun json(): String = JSONObject()
        .put("vars", JSONObject(vars))
        .put("ans", ans)
        .put("mem", mem)
        .put("deg", deg)
        .toString()

    /** Record a calculator result: it becomes `ans`, and the named variable when the expression assigned one. */
    fun record(value: String, assign: String?) {
        ans = value
        if (!assign.isNullOrEmpty()) {
            vars = vars + (assign to value)
        }
        save()
    }

    fun updateDeg(value: Boolean) {
        deg = value
        save()
    }

    fun updateMem(value: String) {
        mem = value
        save()
    }

    private fun save() {
        prefs?.edit()
            ?.putString("vars", JSONObject(vars).toString())
            ?.putString("ans", ans)
            ?.putString("mem", mem)
            ?.putBoolean("deg", deg)
            ?.apply()
    }
}
