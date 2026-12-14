//! JNI bridge for the Android app (`android/`): the desktop logic library
//! (engine, formulas, dates, ebced) exposed to Kotlin. String results that
//! carry structure are JSON. Errors come back as Turkish/English text in the
//! caller's language, never as exceptions across the FFI boundary.
#![allow(clippy::missing_safety_doc)]

use crate::{
    dates,
    engine::{self, Context},
    formulas::{self, Format, Kind},
    i18n::Language,
    numfmt::NumberStyle,
};
use jni::{
    JNIEnv,
    objects::{JClass, JString},
    sys::jboolean,
};
use serde_json::{Value as Json, json};

fn language(turkish: jboolean) -> Language {
    if turkish != 0 {
        Language::Turkish
    } else {
        Language::English
    }
}

fn context() -> Context {
    Context {
        today: Some(dates::today()),
        ..Default::default()
    }
}

fn string<'local>(env: &mut JNIEnv<'local>, value: &JString<'local>) -> String {
    env.get_string(value)
        .map(|s| String::from(s))
        .unwrap_or_default()
}

fn out<'local>(env: &mut JNIEnv<'local>, text: String) -> JString<'local> {
    env.new_string(text).unwrap_or_default()
}

/// `RustCalc.evaluate(expr, turkish)` — one calculator expression, formatted
/// like a desktop result, or `Hata:`/`Error:` plus the message.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_hic000_ebcedcalc_RustCalc_nativeEvaluate<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    expr: JString<'local>,
    turkish: jboolean,
) -> JString<'local> {
    let language = language(turkish);
    let text = string(&mut env, &expr);
    let result = match engine::evaluate(text.trim(), context()) {
        Ok(value) => formulas::format(value, Format::Number, language, NumberStyle::default())
            .unwrap_or_else(|error| error),
        Err(error) => {
            let prefix = if language == Language::Turkish {
                "Hata"
            } else {
                "Error"
            };
            format!("{prefix}: {}", language.text(&error.message))
        }
    };
    out(&mut env, result)
}

/// `RustCalc.formulaList(turkish)` — JSON array of `{id, name, category}`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_hic000_ebcedcalc_RustCalc_nativeFormulaList<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    turkish: jboolean,
) -> JString<'local> {
    let language = language(turkish);
    let list: Vec<Json> = formulas::builtins()
        .iter()
        .map(|f| {
            json!({
                "id": f.id,
                "name": language.text(&f.name),
                "category": language.text(&f.category),
            })
        })
        .collect();
    out(&mut env, Json::Array(list).to_string())
}

/// `RustCalc.formulaMeta(id, turkish)` — JSON `{name, description, inputs,
/// outputs}` for one template, or `{}` when the id is unknown.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_hic000_ebcedcalc_RustCalc_nativeFormulaMeta<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    id: JString<'local>,
    turkish: jboolean,
) -> JString<'local> {
    let language = language(turkish);
    let id = string(&mut env, &id);
    let Some(formula) = formulas::builtins().iter().find(|f| f.id == id) else {
        return out(&mut env, "{}".to_string());
    };
    let meta = json!({
        "name": language.text(&formula.name),
        "description": language.text(&formula.description),
        "inputs": formula.inputs.iter().map(|field| json!({
            "name": field.name,
            "label": language.text(&field.label),
            "kind": match field.kind {
                Kind::Number => "number",
                Kind::Date => "date",
                Kind::Text => "text",
            },
            "default": field.default,
        })).collect::<Vec<_>>(),
        "outputs": formula.outputs.iter().map(|output| json!({
            "label": language.text(&output.label),
        })).collect::<Vec<_>>(),
    });
    out(&mut env, meta.to_string())
}

/// `RustCalc.runFormula(id, valuesJson, turkish)` — evaluate one template with
/// JSON-array-of-strings values; returns `{inputs:[{ok,error}], outputs:
/// [{ok,text}], detail:[lines]}` with results formatted for the language.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_hic000_ebcedcalc_RustCalc_nativeRunFormula<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    id: JString<'local>,
    values: JString<'local>,
    turkish: jboolean,
) -> JString<'local> {
    let language = language(turkish);
    let id = string(&mut env, &id);
    let values: Vec<String> = serde_json::from_str(&string(&mut env, &values)).unwrap_or_default();
    let Some(formula) = formulas::builtins().iter().find(|f| f.id == id) else {
        return out(&mut env, "{}".to_string());
    };
    let run = formulas::run(formula, &values, context());
    let describe = |result: &Result<engine::Value, String>| match result {
        Ok(value) => json!({"ok": true, "text": formulas::format(
            *value, Format::Number, language, NumberStyle::default())
            .unwrap_or_else(|error| language.text(error))}),
        Err(error) => json!({"ok": false, "text": language.text(error)}),
    };
    // Outputs keep their own display format (money, percent, date…).
    let outputs: Vec<Json> = run
        .outputs
        .iter()
        .zip(&formula.outputs)
        .map(|(result, output)| match result {
            Ok(value) => json!({"ok": true, "text": formulas::format(
                *value, output.format, language, NumberStyle::default())
                .unwrap_or_else(|error| language.text(error))}),
            Err(error) => json!({"ok": false, "text": language.text(error)}),
        })
        .collect();
    let result = json!({
        "inputs": run.inputs.iter().map(&describe).collect::<Vec<_>>(),
        "outputs": outputs,
        "detail": run.detail,
    });
    out(&mut env, result.to_string())
}
