package com.hic000.ebcedcalc

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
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
        PhoneState.init(applicationContext)
        CustomFormulas.init(applicationContext)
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
    var formulaCustom by remember { mutableStateOf(false) }
    var editorJson by remember { mutableStateOf<String?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        // Six tabs do not fit a phone width: the tab bar scrolls sideways.
        val tabs = listOf(
            if (turkish) "Hesapla" else "Calculate",
            if (turkish) "Formüller" else "Formulas",
            if (turkish) "Birimler" else "Units",
            if (turkish) "Programcı" else "Programmer",
            if (turkish) "Grafik" else "Plot",
            if (turkish) "Notlar" else "Notes",
        )
        LazyRow {
            itemsIndexed(tabs) { index, label ->
                TextButton(onClick = { tab = index; if (index != 1) { formulaId = null; showEditor = false } }) {
                    Text(
                        label,
                        maxLines = 1,
                        fontWeight = if (tab == index) androidx.compose.ui.text.font.FontWeight.Bold else null,
                    )
                }
            }
        }
        if (tab == 0) {
            CalculatorScreen()
        } else if (tab == 2) {
            UnitsScreen()
        } else if (tab == 3) {
            ProgrammerScreen()
        } else if (tab == 4) {
            PlotScreen()
        } else if (tab == 5) {
            NotesScreen()
        } else if (showEditor) {
            FormulaEditorScreen(
                initialJson = editorJson,
                onCancel = { showEditor = false },
                onSaved = { savedId ->
                    showEditor = false
                    formulaId = savedId
                    formulaCustom = true
                },
            )
        } else if (formulaId == null) {
            FormulaListScreen(
                onPick = { id, custom ->
                    formulaId = id
                    formulaCustom = custom
                },
                onNew = {
                    editorJson = null
                    showEditor = true
                },
            )
        } else {
            FormulaDetailScreen(
                id = formulaId!!,
                custom = formulaCustom,
                onBack = { formulaId = null },
                onEdit = { json ->
                    editorJson = json
                    showEditor = true
                },
                onDelete = {
                    CustomFormulas.delete(formulaId!!)
                    formulaId = null
                },
            )
        }
    }
}

@Composable
private fun CalculatorScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val historyPrefs = remember { context.getSharedPreferences("rustcalc-history", 0) }
    var expr by remember { mutableStateOf("") }
    var history by remember {
        mutableStateOf<List<Pair<String, String>>>(
            try {
                val array = JSONArray(historyPrefs.getString("items", "[]"))
                List(array.length()) { i ->
                    val obj = array.getJSONObject(i)
                    obj.optString("e") to obj.optString("r")
                }
            } catch (e: Exception) {
                emptyList()
            },
        )
    }
    // Evaluate in an effect keyed only by the expression and angle unit, so
    // recording the new `ans` afterwards cannot re-trigger evaluation (an
    // expression like "ans+1" would otherwise loop forever).
    var evaluated by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(expr, PhoneState.deg) {
        evaluated = if (expr.isBlank()) null else JSONObject(
            RustCalc.nativeEvaluate(expr.trim(), PhoneState.json(), turkish),
        )
    }
    LaunchedEffect(evaluated) {
        val obj = evaluated
        val value = obj?.optString("value")?.takeIf { obj.has("value") && !obj.isNull("value") }
        if (!value.isNullOrEmpty()) {
            PhoneState.record(value, obj.optString("assign").takeIf { it.isNotEmpty() })
        }
    }
    val resultText = evaluated?.optString("text") ?: ""
    val resultValue = evaluated?.let { obj ->
        obj.optString("value")?.takeIf { obj.has("value") && !obj.isNull("value") }
    }
    fun saveHistory() {
        val item = expr.trim() to resultText
        if (item.first.isEmpty() || item.second.isEmpty()) {
            return
        }
        history = (listOf(item) + history).distinctBy { it.first }.take(50)
        val array = JSONArray()
        history.forEach { (e, r) -> array.put(JSONObject().put("e", e).put("r", r)) }
        historyPrefs.edit().putString("items", array.toString()).apply()
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Row {
            TextButton(onClick = { PhoneState.updateDeg(true) }) {
                Text("DEG", fontWeight = if (PhoneState.deg) androidx.compose.ui.text.font.FontWeight.Bold else null)
            }
            TextButton(onClick = { PhoneState.updateDeg(false) }) {
                Text("RAD", fontWeight = if (!PhoneState.deg) androidx.compose.ui.text.font.FontWeight.Bold else null)
            }
            if (PhoneState.ans.isNotEmpty()) {
                Text("ans = ${PhoneState.ans}", color = Color.Gray, modifier = Modifier.padding(start = 12.dp, top = 12.dp))
            }
            if (PhoneState.mem.isNotEmpty()) {
                Text("mem = ${PhoneState.mem}", color = Color.Gray, modifier = Modifier.padding(start = 12.dp, top = 12.dp))
            }
        }
        OutlinedTextField(
            value = expr,
            onValueChange = { expr = it },
            label = { Text(if (turkish) "İfade" else "Expression") },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(resultText, fontSize = 32.sp, modifier = Modifier.padding(top = 16.dp))
        Row(modifier = Modifier.padding(top = 8.dp)) {
            TextButton(onClick = { saveHistory() }) {
                Text(if (turkish) "Geçmişe kaydet" else "Save to history")
            }
            TextButton(
                onClick = { resultValue?.let { PhoneState.updateMem(it) } },
                enabled = !resultValue.isNullOrEmpty(),
            ) { Text(if (turkish) "Hafızaya al (MS)" else "Store (MS)") }
            TextButton(onClick = { PhoneState.updateMem("") }) {
                Text(if (turkish) "Hafızayı temizle (MC)" else "Clear memory (MC)")
            }
        }
        if (history.isNotEmpty()) {
            Text(if (turkish) "Geçmiş" else "History", color = Color.Gray, modifier = Modifier.padding(top = 16.dp))
            for ((savedExpr, savedResult) in history) {
                Text(
                    "$savedExpr = $savedResult",
                    modifier = Modifier.fillMaxWidth().clickable { expr = savedExpr }.padding(vertical = 6.dp),
                )
            }
            TextButton(
                onClick = {
                    history = emptyList()
                    historyPrefs.edit().remove("items").apply()
                },
            ) { Text(if (turkish) "Geçmişi temizle" else "Clear history") }
        }
        if (PhoneState.vars.isNotEmpty()) {
            Text(if (turkish) "Değişkenler" else "Variables", color = Color.Gray, modifier = Modifier.padding(top = 16.dp))
            PhoneState.vars.forEach { (name, value) ->
                Text("$name = $value", modifier = Modifier.padding(vertical = 2.dp))
            }
        }
    }
}

private data class FormulaListItem(
    val id: String, val name: String, val category: String, val custom: Boolean,
)

@Composable
private fun FormulaListScreen(onPick: (String, Boolean) -> Unit, onNew: () -> Unit) {
    val items = remember(CustomFormulas.revision) {
        val array = JSONArray(RustCalc.nativeFormulaList(CustomFormulas.json(), turkish))
        List(array.length()) { i ->
            val obj = array.getJSONObject(i)
            FormulaListItem(
                obj.getString("id"), obj.getString("name"),
                obj.optString("category"), obj.optBoolean("custom"),
            )
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        TextButton(onClick = onNew, modifier = Modifier.padding(8.dp)) {
            Text("+ " + if (turkish) "Yeni formül" else "New formula")
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(items) { item ->
                Text(
                    text = item.name + if (item.custom) {
                        if (turkish) "  (özel)" else "  (custom)"
                    } else {
                        ""
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(item.id, item.custom) }
                        .padding(16.dp),
                    fontSize = 18.sp,
                )
            }
        }
    }
}

private data class InputDraft(
    val name: String, val label: String, val kind: String, val def: String,
)

private data class OutputDraft(
    val name: String, val label: String, val expression: String,
    val format: String, val unit: String,
)

@Composable
private fun FormulaEditorScreen(
    initialJson: String?,
    onCancel: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val initial = remember(initialJson) { initialJson?.let { JSONObject(it) } }
    var name by remember(initialJson) { mutableStateOf(initial?.optString("name") ?: "") }
    var category by remember(initialJson) { mutableStateOf(initial?.optString("category") ?: "") }
    var description by remember(initialJson) { mutableStateOf(initial?.optString("description") ?: "") }
    var error by remember { mutableStateOf("") }
    val inputs = remember(initialJson) {
        androidx.compose.runtime.mutableStateListOf<InputDraft>().apply {
            val specs = initial?.optJSONArray("inputs")
            if (specs != null && specs.length() > 0) {
                for (i in 0 until specs.length()) {
                    val s = specs.getJSONObject(i)
                    add(InputDraft(s.optString("name"), s.optString("label"), s.optString("kind", "number").ifEmpty { "number" }, s.optString("default")))
                }
            } else {
                add(InputDraft("a", "A", "number", "1"))
            }
        }
    }
    val outputs = remember(initialJson) {
        androidx.compose.runtime.mutableStateListOf<OutputDraft>().apply {
            val specs = initial?.optJSONArray("outputs")
            if (specs != null && specs.length() > 0) {
                for (i in 0 until specs.length()) {
                    val s = specs.getJSONObject(i)
                    add(OutputDraft(s.optString("name"), s.optString("label"), s.optString("expression"), s.optString("format", "number").ifEmpty { "number" }, s.optString("unit")))
                }
            } else {
                add(OutputDraft("result", if (turkish) "Sonuç" else "Result", "a * 2", "number", ""))
            }
        }
    }
    val kinds = listOf("number", "date", "text")
    fun kindLabel(kind: String) = when (kind) {
        "date" -> if (turkish) "Tarih" else "Date"
        "text" -> if (turkish) "Metin" else "Text"
        else -> if (turkish) "Sayı" else "Number"
    }
    val formats = listOf(
        "number" to if (turkish) "Sayı" else "Number",
        "money" to if (turkish) "Para (2 ondalık)" else "Money (2 decimals)",
        "percent" to if (turkish) "Yüzde" else "Percent",
        "date" to if (turkish) "Tarih" else "Date",
        "weekday" to if (turkish) "Hafta günü" else "Day of the week",
    )

    fun save() {
        val initialId = initial?.optString("id") ?: ""
        val id = if (initialId.startsWith("custom-")) initialId else CustomFormulas.newId()
        val inputsJson = JSONArray()
        inputs.forEach { inputsJson.put(JSONObject().put("name", it.name.trim()).put("label", it.label.trim()).put("kind", it.kind).put("default", it.def)) }
        val outputsJson = JSONArray()
        outputs.forEach {
            outputsJson.put(
                JSONObject().put("name", it.name.trim()).put("label", it.label.trim())
                    .put("expression", it.expression.trim()).put("format", it.format)
                    .put("unit", it.unit.trim()),
            )
        }
        val obj = JSONObject()
            .put("id", id)
            .put("name", name.trim())
            .put("category", category.trim())
            .put("description", description.trim())
            .put("inputs", inputsJson)
            .put("outputs", outputsJson)
        val validationError = RustCalc.nativeValidateFormula(obj.toString(), turkish)
        if (validationError.isNotEmpty()) {
            error = validationError
        } else {
            CustomFormulas.upsert(obj.toString())
            onSaved(id)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Button(onClick = onCancel) { Text(if (turkish) "Geri" else "Back") }
            Text(
                if (turkish) "Formül düzenleyici" else "Formula editor",
                fontSize = 20.sp,
                modifier = Modifier.weight(1f).padding(start = 12.dp),
            )
            Button(onClick = { save() }) { Text(if (turkish) "Kaydet" else "Save") }
        }
        if (error.isNotEmpty()) {
            Text(error, color = Color.Red, modifier = Modifier.padding(top = 8.dp))
        }
        OutlinedTextField(
            value = name, onValueChange = { name = it },
            label = { Text(if (turkish) "Ad" else "Name") },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
        OutlinedTextField(
            value = category, onValueChange = { category = it },
            label = { Text(if (turkish) "Kategori" else "Category") },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        OutlinedTextField(
            value = description, onValueChange = { description = it },
            label = { Text(if (turkish) "Açıklama" else "Description") },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Text(if (turkish) "Girdiler" else "Inputs", fontSize = 18.sp, modifier = Modifier.padding(top = 16.dp))
        inputs.forEachIndexed { index, draft ->
            Row(modifier = Modifier.padding(top = 8.dp)) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { inputs[index] = draft.copy(name = it) },
                    label = { Text(if (turkish) "Ad" else "Name") },
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = draft.label,
                    onValueChange = { inputs[index] = draft.copy(label = it) },
                    label = { Text(if (turkish) "Etiket" else "Label") },
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
                TextButton(onClick = {
                    val next = kinds[(kinds.indexOf(draft.kind) + 1) % kinds.size]
                    inputs[index] = draft.copy(kind = next)
                }) { Text(kindLabel(draft.kind)) }
                TextButton(onClick = { inputs.removeAt(index) }) { Text("×") }
            }
            OutlinedTextField(
                value = draft.def,
                onValueChange = { inputs[index] = draft.copy(def = it) },
                label = { Text(if (turkish) "Varsayılan" else "Default") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (inputs.size < 20) {
            TextButton(onClick = { inputs.add(InputDraft("input${inputs.size + 1}", "", "number", "")) }) {
                Text("+ " + if (turkish) "Girdi ekle" else "Add input")
            }
        }
        Text(if (turkish) "Sonuçlar" else "Results", fontSize = 18.sp, modifier = Modifier.padding(top = 16.dp))
        outputs.forEachIndexed { index, draft ->
            Row(modifier = Modifier.padding(top = 8.dp)) {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { outputs[index] = draft.copy(name = it) },
                    label = { Text(if (turkish) "Ad" else "Name") },
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = draft.label,
                    onValueChange = { outputs[index] = draft.copy(label = it) },
                    label = { Text(if (turkish) "Etiket" else "Label") },
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
                TextButton(onClick = { outputs.removeAt(index) }) { Text("×") }
            }
            Row {
                OutlinedTextField(
                    value = draft.expression,
                    onValueChange = { outputs[index] = draft.copy(expression = it) },
                    label = { Text(if (turkish) "İfade" else "Expression") },
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = draft.unit,
                    onValueChange = { outputs[index] = draft.copy(unit = it) },
                    label = { Text(if (turkish) "Birim" else "Unit") },
                    modifier = Modifier.weight(0.5f).padding(start = 8.dp),
                )
            }
            LazyRow {
                items(formats) { (value, label) ->
                    TextButton(onClick = { outputs[index] = draft.copy(format = value) }) {
                        Text(
                            label,
                            fontWeight = if (draft.format == value) androidx.compose.ui.text.font.FontWeight.Bold else null,
                        )
                    }
                }
            }
        }
        if (outputs.size < 20) {
            TextButton(onClick = { outputs.add(OutputDraft("result${outputs.size + 1}", "", "", "number", "")) }) {
                Text("+ " + if (turkish) "Sonuç ekle" else "Add result")
            }
        }
    }
}

@Composable
private fun FormulaDetailScreen(
    id: String,
    custom: Boolean,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val meta = remember(id, CustomFormulas.revision) {
        JSONObject(RustCalc.nativeFormulaMeta(id, CustomFormulas.json(), turkish))
    }
    val inputSpecs = meta.optJSONArray("inputs") ?: JSONArray()
    var values by remember(id, CustomFormulas.revision) {
        mutableStateOf(List(inputSpecs.length()) { i -> inputSpecs.getJSONObject(i).optString("default") })
    }
    val run = remember(id, values, CustomFormulas.revision) {
        JSONObject(
            RustCalc.nativeRunFormula(
                id, JSONArray(values).toString(), PhoneState.json(),
                CustomFormulas.json(), turkish,
            ),
        )
    }
    val inputResults = run.optJSONArray("inputs")
    val outputResults = run.optJSONArray("outputs")
    val outputSpecs = meta.optJSONArray("outputs") ?: JSONArray()
    val detail = run.optJSONArray("detail")

    Column(modifier = Modifier.padding(16.dp)) {
        Row {
            Button(onClick = onBack) { Text(if (turkish) "Geri" else "Back") }
            if (custom) {
                TextButton(onClick = { CustomFormulas.get(id)?.let(onEdit) }) {
                    Text(if (turkish) "Düzenle" else "Edit")
                }
                TextButton(onClick = onDelete) {
                    Text(if (turkish) "Sil" else "Delete", color = Color.Red)
                }
            } else {
                TextButton(onClick = { onEdit(meta.toString()) }) {
                    Text(if (turkish) "Özelleştir" else "Customize")
                }
            }
        }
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
        else JSONObject(RustCalc.nativeConvert(value.trim(), category, from, to, PhoneState.json(), turkish))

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
private fun ProgrammerScreen() {
    var bits by remember { mutableIntStateOf(64) }
    var signed by remember { mutableStateOf(false) }
    var radix by remember { mutableIntStateOf(10) }
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var op by remember { mutableStateOf("") }
    val ops = listOf(
        "" to if (turkish) "Yok" else "None", "+" to "+", "-" to "−", "*" to "×",
        "/" to "÷", "%" to "MOD", "AND" to "AND", "OR" to "OR", "XOR" to "XOR",
        "NOT" to "NOT", "NEG" to "NEG", "SHL" to "SHL", "SHR" to "SHR",
    )
    val result = if (a.isBlank()) null else JSONObject(
        RustCalc.nativeProgrammer(bits, signed, radix, a.trim(), b.trim(), op, turkish),
    )

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text(if (turkish) "Programcı" else "Programmer", fontSize = 24.sp)
        Row(modifier = Modifier.padding(top = 12.dp)) {
            for (size in listOf(8, 16, 32, 64)) {
                TextButton(onClick = { bits = size }) {
                    Text(
                        size.toString(),
                        fontWeight = if (bits == size) androidx.compose.ui.text.font.FontWeight.Bold else null,
                    )
                }
            }
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(if (turkish) "İmzalı (eksi işaretli)" else "Signed")
            Switch(checked = signed, onCheckedChange = { signed = it })
        }
        Row {
            for ((label, value) in listOf("HEX" to 16, "DEC" to 10, "OCT" to 8, "BIN" to 2)) {
                TextButton(onClick = { radix = value }) {
                    Text(
                        label,
                        fontWeight = if (radix == value) androidx.compose.ui.text.font.FontWeight.Bold else null,
                    )
                }
            }
        }
        OutlinedTextField(
            value = a,
            onValueChange = { a = it },
            label = { Text(if (turkish) "Değer" else "Value") },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = b,
            onValueChange = { b = it },
            label = { Text(if (turkish) "İkinci değer" else "Second operand") },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        LazyRow(modifier = Modifier.padding(top = 8.dp)) {
            items(ops) { (value, label) ->
                TextButton(onClick = { op = value }) {
                    Text(
                        label,
                        fontWeight = if (op == value) androidx.compose.ui.text.font.FontWeight.Bold else null,
                    )
                }
            }
        }
        if (result != null) {
            if (!result.optBoolean("ok", false)) {
                Text(result.optString("error"), color = Color.Red, modifier = Modifier.padding(top = 16.dp))
            } else {
                Text(result.optString("dec"), fontSize = 32.sp, modifier = Modifier.padding(top = 16.dp))
                Text("HEX: ${result.optString("hex")}")
                Text("OCT: ${result.optString("oct")}")
                Text("BIN: ${result.optString("grouped")}")
                val pattern = result.optString("pattern").toULongOrNull()
                if (pattern != null) {
                    for (rowStart in (bits - 1) downTo 0 step 8) {
                        Row(modifier = Modifier.padding(top = 4.dp)) {
                            for (bit in rowStart downTo maxOf(0, rowStart - 7)) {
                                val on = (pattern shr bit) and 1uL == 1uL
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 2.dp)
                                        .border(1.dp, Color.Gray)
                                        .background(if (on) Color(0xFF3F51B5) else Color.Transparent)
                                        .clickable {
                                            val flipped = pattern xor (1uL shl bit)
                                            a = when (radix) {
                                                16 -> flipped.toString(16).uppercase()
                                                8 -> flipped.toString(8)
                                                2 -> flipped.toString(2)
                                                else -> flipped.toString()
                                            }
                                        }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = androidx.compose.ui.Alignment.Center,
                                ) {
                                    Text(
                                        if (on) "1" else "0",
                                        fontSize = 14.sp,
                                        color = if (on) Color.White else Color.Gray,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class PlotView(val cx: Double = 0.0, val cy: Double = 0.0, val span: Double = 10.0)

@OptIn(ExperimentalTextApi::class)
@Composable
private fun PlotScreen() {
    var f by remember { mutableStateOf("sin(x)") }
    var g by remember { mutableStateOf("") }
    var h by remember { mutableStateOf("") }
    var view by remember { mutableStateOf(PlotView()) }
    var dragPx by remember { mutableStateOf(Offset.Zero) }
    var zoomAcc by remember { mutableStateOf(1f) }
    var centroidPx by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    fun commitGesture() {
        val w = boxSize.width.toFloat().coerceAtLeast(1f)
        val hgt = boxSize.height.toFloat().coerceAtLeast(1f)
        val newSpan = (view.span * zoomAcc.toDouble()).coerceIn(1e-4, 1e6)
        val applied = newSpan / view.span
        val anchorX = view.cx - view.span + 2.0 * view.span * (centroidPx.x / w)
        val anchorY = view.cy + view.span - 2.0 * view.span * (centroidPx.y / hgt)
        var ncx = anchorX + (view.cx - anchorX) * applied
        var ncy = anchorY + (view.cy - anchorY) * applied
        ncx -= (dragPx.x / w) * 2.0 * newSpan
        ncy -= (dragPx.y / hgt) * 2.0 * newSpan
        view = PlotView(
            ncx.coerceIn(-1e9, 1e9),
            ncy.coerceIn(-1e9, 1e9),
            newSpan,
        )
        dragPx = Offset.Zero
        zoomAcc = 1f
    }

    // The 1.7 gestures API has no gesture-end callback: commit the preview
    // transform into the viewport once the fingers rest for a moment.
    LaunchedEffect(dragPx, zoomAcc) {
        if (dragPx != Offset.Zero || zoomAcc != 1f) {
            kotlinx.coroutines.delay(180)
            commitGesture()
        }
    }

    val plot = remember(f, g, h, view) {
        JSONObject(
            RustCalc.nativePlot(
                JSONArray(listOf(f, g, h)).toString(), view.cx, view.cy, view.span, PhoneState.json(), turkish,
            ),
        )
    }
    val curves = plot.optJSONArray("curves")
    val curveColors = listOf(Color(0xFF3F51B5), Color(0xFFE91E63), Color(0xFF009688))
    val labelStyle = TextStyle(fontSize = 10.sp, color = Color.Gray)
    val textMeasurer = rememberTextMeasurer()

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(if (turkish) "Grafik" else "Plot a graph", fontSize = 24.sp)
            TextButton(onClick = { view = PlotView() }) {
                Text(if (turkish) "Sıfırla" else "Reset")
            }
            TextButton(onClick = {
                view = view.copy(span = (view.span * 1.25).coerceIn(1e-4, 1e6))
            }) { Text("−") }
            TextButton(onClick = {
                view = view.copy(span = (view.span * 0.8).coerceIn(1e-4, 1e6))
            }) { Text("+") }
        }
        listOf(
            Triple("f(x)", f) { v: String -> f = v },
            Triple("g(x)", g) { v: String -> g = v },
            Triple("h(x)", h) { v: String -> h = v },
        ).forEachIndexed { index, (label, value, setter) ->
            OutlinedTextField(
                value = value,
                onValueChange = setter,
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            val error = curves?.optJSONObject(index)?.optString("error") ?: ""
            if (error.isNotEmpty()) {
                Text(error, color = Color.Red)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .padding(top = 12.dp)
                .border(1.dp, Color.LightGray)
                .onSizeChanged { boxSize = it },
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = dragPx.x
                        translationY = dragPx.y
                        scaleX = zoomAcc
                        scaleY = zoomAcc
                        if (size.width > 0f && size.height > 0f) {
                            transformOrigin = TransformOrigin(
                                centroidPx.x / size.width,
                                centroidPx.y / size.height,
                            )
                        }
                    }
                    .pointerInput(f, g, h, view) {
                        detectTapGestures(onDoubleTap = {
                            view = PlotView()
                            dragPx = Offset.Zero
                            zoomAcc = 1f
                        })
                    }
                    .pointerInput(f, g, h, view) {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            centroidPx = centroid
                            dragPx += pan
                            zoomAcc = (zoomAcc * zoom).coerceIn(0.05f, 20f)
                        }
                    },
            ) {
                val w = size.width
                val hgt = size.height
                fun px(x: Double) = ((x - (view.cx - view.span)) / (2.0 * view.span) * w).toFloat()
                fun py(y: Double) = (hgt - (y - (view.cy - view.span)) / (2.0 * view.span) * hgt).toFloat()
                fun inExpanded(x: Float, y: Float) =
                    x.isFinite() && y.isFinite() && x >= -w && x <= 2 * w && y >= -hgt && y <= 2 * hgt

                val grid = Color(0xFFE5E5E5)
                val ticksX = plot.optJSONArray("xTicks")
                if (ticksX != null) {
                    for (i in 0 until ticksX.length()) {
                        val tick = ticksX.getJSONObject(i)
                        val x = px(tick.optDouble("v"))
                        if (x in 0f..w) {
                            drawLine(grid, Offset(x, 0f), Offset(x, hgt), 1f)
                            val layout = textMeasurer.measure(tick.optString("label"), labelStyle)
                            drawText(
                                textMeasurer, tick.optString("label"),
                                topLeft = Offset(x - layout.size.width / 2f, hgt - layout.size.height - 2f),
                                style = labelStyle,
                            )
                        }
                    }
                }
                val ticksY = plot.optJSONArray("yTicks")
                if (ticksY != null) {
                    for (i in 0 until ticksY.length()) {
                        val tick = ticksY.getJSONObject(i)
                        val y = py(tick.optDouble("v"))
                        if (y in 0f..hgt) {
                            drawLine(grid, Offset(0f, y), Offset(w, y), 1f)
                            drawText(
                                textMeasurer, tick.optString("label"),
                                topLeft = Offset(4f, y - 6f),
                                style = labelStyle,
                            )
                        }
                    }
                }
                val zeroX = px(0.0)
                if (zeroX in 0f..w) {
                    drawLine(Color(0xFFBDBDBD), Offset(zeroX, 0f), Offset(zeroX, hgt), 2f)
                }
                val zeroY = py(0.0)
                if (zeroY in 0f..hgt) {
                    drawLine(Color(0xFFBDBDBD), Offset(0f, zeroY), Offset(w, zeroY), 2f)
                }

                clipRect {
                    if (curves != null) {
                        for (i in 0 until curves.length()) {
                            val segments = curves.optJSONObject(i)?.optJSONArray("segments") ?: continue
                            val color = curveColors[i % curveColors.size]
                            for (s in 0 until segments.length()) {
                                val segment = segments.getJSONArray(s)
                                val path = Path()
                                var penDown = false
                                for (p in 0 until segment.length()) {
                                    val point = segment.getJSONArray(p)
                                    val x = px(point.optDouble(0))
                                    val y = py(point.optDouble(1))
                                    if (!inExpanded(x, y)) {
                                        penDown = false
                                        continue
                                    }
                                    if (penDown) path.lineTo(x, y) else path.moveTo(x, y)
                                    penDown = true
                                }
                                drawPath(path, color, style = Stroke(2.5f))
                            }
                        }
                    }
                    val points = plot.optJSONArray("points")
                    if (points != null) {
                        for (i in 0 until points.length()) {
                            val pt = points.getJSONObject(i)
                            val x = px(pt.optDouble("x"))
                            val y = py(pt.optDouble("y"))
                            if (inExpanded(x, y)) {
                                drawCircle(Color.Red, radius = 6f, center = Offset(x, y))
                            }
                        }
                    }
                }
            }
        }
        Text(
            if (turkish) "Sürükle: kaydır · Kıskaç: yakınlaştır · Çift dokun: sıfırla"
            else "Drag: pan · Pinch: zoom · Double-tap: reset",
            color = Color.Gray,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun NotesScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("rustcalc-notes", 0) }
    // Pages persist as a JSON array of texts plus the active index; a legacy
    // single "page" value migrates to the first page.
    var pages by remember {
        val stored = prefs.getString("pages", null)
        val initial = if (stored != null) {
            try {
                val array = JSONArray(stored)
                List(array.length()) { array.optString(it) }.ifEmpty { listOf("") }
            } catch (e: Exception) {
                listOf("")
            }
        } else {
            val legacy = prefs.getString("page", null)
            val sample = listOf(
                "# " + if (turkish) "Notlar — her satır canlı hesaplanır" else "Notes — every line calculates live",
                "price = 80",
                "price + 10%",
                "36 km/h to m/s",
                "500 usd to try",
            ).joinToString("\n")
            listOf(legacy ?: sample)
        }
        mutableStateOf(initial)
    }
    var active by remember { mutableIntStateOf(prefs.getInt("active", 0).coerceIn(0, pages.lastIndex.coerceAtLeast(0))) }
    LaunchedEffect(pages, active) {
        kotlinx.coroutines.delay(400)
        val array = JSONArray()
        pages.forEach { array.put(it) }
        prefs.edit().putString("pages", array.toString()).putInt("active", active).apply()
    }
    val text = pages[active]
    val lines = remember(text) {
        val array = JSONArray(RustCalc.nativeNotes(text, PhoneState.json(), turkish))
        List(array.length()) { i ->
            val obj = array.getJSONObject(i)
            obj.optString("kind") to obj.optString("text")
        }
    }
    val sourceLines = text.split("\n")

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text(if (turkish) "Math notes" else "Math notes", fontSize = 24.sp)
        Row(modifier = Modifier.padding(top = 8.dp)) {
            pages.forEachIndexed { i, _ ->
                TextButton(onClick = { active = i }) {
                    Text(
                        (i + 1).toString(),
                        fontWeight = if (active == i) androidx.compose.ui.text.font.FontWeight.Bold else null,
                    )
                }
            }
            TextButton(onClick = {
                pages = pages + ""
                active = pages.lastIndex
            }) { Text("+ " + if (turkish) "Yeni sayfa" else "New page") }
            if (pages.size > 1) {
                TextButton(onClick = {
                    val remaining = pages.filterIndexed { i, _ -> i != active }
                    pages = remaining
                    active = active.coerceAtMost(remaining.lastIndex)
                }) { Text(if (turkish) "Sayfayı sil" else "Delete page") }
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = { changed -> pages = pages.mapIndexed { i, p -> if (i == active) changed else p } },
            label = { Text(if (turkish) "Sayfa" else "Page") },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            minLines = 6,
        )
        for (i in sourceLines.indices) {
            val (kind, resultText) = lines.getOrElse(i) { "note" to "" }
            Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text(
                    sourceLines[i],
                    modifier = Modifier.weight(1f),
                    color = if (kind == "note") Color.Gray else Color.Unspecified,
                )
                if (kind != "note") {
                    Text(
                        resultText,
                        color = if (kind == "error") Color.Red else Color(0xFF2E7D32),
                        modifier = Modifier.padding(start = 12.dp),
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
