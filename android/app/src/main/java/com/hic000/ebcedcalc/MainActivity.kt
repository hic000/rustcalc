package com.hic000.ebcedcalc

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** True when the device language is Turkish; all Rust formatting follows it. */
private val turkish: Boolean
    get() = Locale.getDefault().language == "tr"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    App()
                }
            }
        }
    }
}

@Composable
private fun App() {
    var tab by remember { mutableStateOf(0) }
    var formulaId by remember { mutableStateOf<String?>(null) }
    Column(modifier = Modifier.fillMaxSize()) {
        Row {
            TextButton(onClick = { tab = 0; formulaId = null }) {
                Text(if (turkish) "Hesapla" else "Calculate", fontWeight = if (tab == 0) androidx.compose.ui.text.font.FontWeight.Bold else null)
            }
            TextButton(onClick = { tab = 1 }) {
                Text(if (turkish) "Formüller" else "Formulas", fontWeight = if (tab == 1) androidx.compose.ui.text.font.FontWeight.Bold else null)
            }
            TextButton(onClick = { tab = 2; formulaId = null }) {
                Text(if (turkish) "Birimler" else "Units", fontWeight = if (tab == 2) androidx.compose.ui.text.font.FontWeight.Bold else null)
            }
        }
        if (tab == 0) {
            CalculatorScreen()
        } else if (tab == 2) {
            UnitsScreen()
        } else if (formulaId == null) {
            FormulaListScreen { formulaId = it }
        } else {
            FormulaDetailScreen(formulaId!!) { formulaId = null }
        }
    }
}

@Composable
private fun CalculatorScreen() {
    var expr by remember { mutableStateOf("") }
    val result = if (expr.isBlank()) "" else RustCalc.nativeEvaluate(expr.trim(), turkish)
    Column(modifier = Modifier.padding(16.dp)) {
        OutlinedTextField(
            value = expr,
            onValueChange = { expr = it },
            label = { Text(if (turkish) "İfade" else "Expression") },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(result, fontSize = 32.sp, modifier = Modifier.padding(top = 16.dp))
    }
}

private data class FormulaListItem(val id: String, val name: String, val category: String)

@Composable
private fun FormulaListScreen(onPick: (String) -> Unit) {
    val items = remember {
        val array = JSONArray(RustCalc.nativeFormulaList(turkish))
        List(array.length()) { i ->
            val obj = array.getJSONObject(i)
            FormulaListItem(obj.getString("id"), obj.getString("name"), obj.optString("category"))
        }
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(items) { item ->
            Text(
                text = item.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPick(item.id) }
                    .padding(16.dp),
                fontSize = 18.sp,
            )
        }
    }
}

@Composable
private fun FormulaDetailScreen(id: String, onBack: () -> Unit) {
    val meta = remember(id) { JSONObject(RustCalc.nativeFormulaMeta(id, turkish)) }
    val inputSpecs = meta.getJSONArray("inputs")
    var values by remember(id) {
        mutableStateOf(List(inputSpecs.length()) { i -> inputSpecs.getJSONObject(i).optString("default") })
    }
    val run = remember(id, values) {
        JSONObject(RustCalc.nativeRunFormula(id, JSONArray(values).toString(), turkish))
    }
    val inputResults = run.optJSONArray("inputs")
    val outputResults = run.optJSONArray("outputs")
    val outputSpecs = meta.getJSONArray("outputs")
    val detail = run.optJSONArray("detail")

    Column(modifier = Modifier.padding(16.dp)) {
        Button(onClick = onBack) { Text(if (turkish) "Geri" else "Back") }
        Text(meta.optString("name"), fontSize = 24.sp, modifier = Modifier.padding(top = 12.dp))
        val description = meta.optString("description")
        if (description.isNotEmpty()) {
            Text(description, color = Color.Gray)
        }
        for (i in 0 until inputSpecs.length()) {
            val spec = inputSpecs.getJSONObject(i)
            OutlinedTextField(
                value = values[i],
                onValueChange = { changed -> values = values.mapIndexed { j, v -> if (j == i) changed else v } },
                label = { Text(spec.optString("label")) },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            val inputResult = inputResults?.optJSONObject(i)
            if (inputResult != null && !inputResult.optBoolean("ok", true)) {
                Text(inputResult.optString("text"), color = Color.Red)
            }
        }
        for (i in 0 until outputSpecs.length()) {
            val spec = outputSpecs.getJSONObject(i)
            val outputResult = outputResults?.optJSONObject(i)
            Text(spec.optString("label"), color = Color.Gray, modifier = Modifier.padding(top = 16.dp))
            Text(
                outputResult?.optString("text") ?: "",
                fontSize = 24.sp,
                color = if (outputResult != null && !outputResult.optBoolean("ok", true)) Color.Red else Color.Unspecified,
            )
        }
        if (detail != null && detail.length() > 0) {
            val lines = List(detail.length()) { detail.optString(it) }
            Text(if (turkish) "Harf dökümü" else "Letter breakdown", color = Color.Gray, modifier = Modifier.padding(top = 16.dp))
            Text(lines.joinToString("\n"))
        }
    }
}

private data class UnitCategory(val name: String, val names: List<String>, val symbols: List<String>)

@Composable
private fun UnitsScreen() {
    val categories = remember {
        val array = JSONArray(RustCalc.nativeUnitCategories(turkish))
        List(array.length()) { i ->
            val obj = array.getJSONObject(i)
            val units = obj.getJSONArray("units")
            UnitCategory(
                obj.getString("name"),
                List(units.length()) { units.getJSONObject(it).getString("name") },
                List(units.length()) { units.getJSONObject(it).getString("symbol") },
            )
        }
    }
    var category by remember { mutableIntStateOf(0) }
    var from by remember { mutableIntStateOf(0) }
    var to by remember { mutableIntStateOf(1) }
    var value by remember { mutableStateOf("") }
    val units = categories[category]
    val converted = if (value.isBlank()) null
        else JSONObject(RustCalc.nativeConvert(value.trim(), category, from, to, turkish))

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text(if (turkish) "Birim çevir" else "Convert units", fontSize = 24.sp)
        LazyRow(modifier = Modifier.padding(top = 12.dp)) {
            itemsIndexed(categories) { i, item ->
                TextButton(onClick = { category = i; from = 0; to = 1 }) {
                    Text(
                        item.name,
                        fontWeight = if (i == category) androidx.compose.ui.text.font.FontWeight.Bold else null,
                    )
                }
            }
        }
        Text(if (turkish) "Kaynak" else "From", color = Color.Gray, modifier = Modifier.padding(top = 12.dp))
        UnitPicker(units, from) { from = it }
        TextButton(onClick = { val tmp = from; from = to; to = tmp }) {
            Text("⇄ " + if (turkish) "Birimleri değiştir" else "Swap units")
        }
        Text(if (turkish) "Hedef" else "To", color = Color.Gray)
        UnitPicker(units, to) { to = it }
        OutlinedTextField(
            value = value,
            onValueChange = { value = it },
            label = { Text(if (turkish) "Değer (ifade olabilir)" else "Value (may be an expression)") },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
        if (converted != null) {
            val ok = converted.optBoolean("ok", false)
            Text(
                converted.optString("text"),
                fontSize = 28.sp,
                color = if (ok) Color.Unspecified else Color.Red,
                modifier = Modifier.padding(top = 16.dp),
            )
            val all = converted.optJSONArray("all")
            if (all != null && all.length() > 0) {
                Text(if (turkish) "Her birimde" else "Every unit", color = Color.Gray, modifier = Modifier.padding(top = 20.dp))
                for (i in 0 until all.length()) {
                    val row = all.getJSONObject(i)
                    Text(
                        "${row.optString("name")} · ${row.optString("text")}",
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { to = row.optInt("index", to) }
                            .padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun UnitPicker(units: UnitCategory, selected: Int, onPick: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Text("${units.names[selected]} (${units.symbols[selected]})")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            units.names.forEachIndexed { i, name ->
                DropdownMenuItem(
                    text = { Text("$name (${units.symbols[i]})") },
                    onClick = { onPick(i); expanded = false },
                )
            }
        }
    }
}
