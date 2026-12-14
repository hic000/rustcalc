//! JNI bridge for the Android app (`android/`): the desktop logic library
//! (engine, formulas, dates, ebced) exposed to Kotlin. String results that
//! carry structure are JSON. Errors come back as Turkish/English text in the
//! caller's language, never as exceptions across the FFI boundary.
#![allow(clippy::missing_safety_doc)]

use crate::{
    dates,
    engine::{self, Context, Value},
    formulas::{self, Format, Kind},
    i18n::Language,
    notes::{self, Line, Rates},
    numfmt::NumberStyle,
    plot::{self, Viewport},
    programmer::{Op, Word},
    units,
};
use jni::{
    JNIEnv,
    objects::{JClass, JString},
    sys::{jboolean, jint},
};
use rust_decimal::prelude::ToPrimitive;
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

/// `RustCalc.unitCategories(turkish)` — JSON array of `{name, units:[{name,
/// symbol}]}` for every conversion category, names in the caller's language.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_hic000_ebcedcalc_RustCalc_nativeUnitCategories<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    turkish: jboolean,
) -> JString<'local> {
    let language = language(turkish);
    let categories: Vec<Json> = units::CATEGORIES
        .iter()
        .map(|category| {
            json!({
                "name": language.text(category.name),
                "units": category.units.iter().map(|unit| json!({
                    "name": language.text(unit.name),
                    "symbol": unit.symbol,
                })).collect::<Vec<_>>(),
            })
        })
        .collect();
    out(&mut env, Json::Array(categories).to_string())
}

/// `RustCalc.convert(expr, category, from, to, turkish)` — evaluate `expr`,
/// convert it, and return JSON `{result, all:[{name, text}]}` where `result`
/// is the formatted target amount (or an error message) and `all` lists the
/// value in every unit of the category.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_hic000_ebcedcalc_RustCalc_nativeConvert<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    expr: JString<'local>,
    category: jint,
    from: jint,
    to: jint,
    turkish: jboolean,
) -> JString<'local> {
    let language = language(turkish);
    let text = string(&mut env, &expr);
    let format = |value: rust_decimal::Decimal| {
        formulas::format(
            Value::exact(value),
            Format::Number,
            language,
            NumberStyle::default(),
        )
        .unwrap_or_else(|error| error)
    };
    let result = engine::evaluate(text.trim(), context())
        .map(|value| value.number)
        .map_err(|error| error.message)
        .and_then(|value| {
            units::convert(
                value,
                usize::try_from(category).unwrap_or(usize::MAX),
                usize::try_from(from).unwrap_or(usize::MAX),
                usize::try_from(to).unwrap_or(usize::MAX),
            )
            .map(|converted| (value, converted))
        });
    let json = match result {
        Ok((value, converted)) => {
            let cat = category as usize;
            let from = from as usize;
            let all: Vec<Json> = units::CATEGORIES[cat]
                .units
                .iter()
                .enumerate()
                .filter_map(|(i, unit)| {
                    units::convert(value, cat, from, i).ok().map(|converted| {
                        json!({
                            "index": i,
                            "name": language.text(unit.name),
                            "text": format!("{} {}", format(converted), unit.symbol),
                        })
                    })
                })
                .collect();
            json!({
                "ok": true,
                "text": format!("{} {}", format(converted), units::CATEGORIES[cat].units[to as usize].symbol),
                "all": all,
            })
        }
        Err(error) => json!({"ok": false, "text": language.text(&error), "all": []}),
    };
    out(&mut env, json.to_string())
}

/// `RustCalc.programmer(bits, signed, radix, aText, bText, op, turkish)` —
/// parse the operands in the chosen base, apply the operation ("" or "NONE"
/// just converts), and return JSON `{ok, error, pattern, dec, hex, oct, bin,
/// grouped}` for the resulting bit pattern, or `{ok:false, error}`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_hic000_ebcedcalc_RustCalc_nativeProgrammer<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    bits: jint,
    signed: jboolean,
    radix: jint,
    a_text: JString<'local>,
    b_text: JString<'local>,
    op: JString<'local>,
    turkish: jboolean,
) -> JString<'local> {
    let language = language(turkish);
    let word = Word {
        bits: u32::try_from(bits).unwrap_or(64),
        signed: signed != 0,
    };
    let radix = u32::try_from(radix).unwrap_or(10);
    let a = string(&mut env, &a_text);
    let b = string(&mut env, &b_text);
    let op_name = string(&mut env, &op);
    let fail = |error: String| json!({"ok": false, "error": language.text(&error)});
    let result = word.parse(&a, radix).map_err(|error| error).and_then(|pa| {
        let operation = match op_name.trim() {
            "" | "NONE" => None,
            "+" => Some(Op::Add),
            "-" => Some(Op::Sub),
            "*" => Some(Op::Mul),
            "/" => Some(Op::Div),
            "%" => Some(Op::Mod),
            "AND" => Some(Op::And),
            "OR" => Some(Op::Or),
            "XOR" => Some(Op::Xor),
            "NOT" => Some(Op::Not),
            "NEG" => Some(Op::Neg),
            "SHL" => Some(Op::Shl),
            "SHR" => Some(Op::Shr),
            _ => None,
        };
        match operation {
            None => Ok(pa),
            Some(Op::Not) => word.apply(Op::Not, pa, 0),
            Some(Op::Neg) => word.apply(Op::Neg, pa, 0),
            Some(operation) => word
                .parse(&b, radix)
                .and_then(|pb| word.apply(operation, pa, pb)),
        }
    });
    let json = match result {
        Ok(pattern) => {
            let unsigned = Word {
                bits: word.bits,
                signed: false,
            };
            json!({
                "ok": true,
                "pattern": unsigned.format(pattern, 10),
                "dec": word.format(pattern, 10),
                "hex": word.format(pattern, 16),
                "oct": word.format(pattern, 8),
                "bin": word.format(pattern, 2),
                "grouped": word.grouped_binary(pattern),
            })
        }
        Err(error) => fail(error),
    };
    out(&mut env, json.to_string())
}

/// `RustCalc.plot(exprsJson, centerX, centerY, span, turkish)` — sample up to
/// three functions of x (radians, as on the desktop) in a viewport and return
/// JSON `{curves:[{error, segments:[[[x,y]…]…]}], points:[{curve, x, y}],
/// xTicks:[{v,label}], yTicks:[{v,label}]}`. Points are roots (y = 0) and
/// pairwise intersections, matching the desktop plot.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_hic000_ebcedcalc_RustCalc_nativePlot<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    exprs: JString<'local>,
    center_x: f64,
    center_y: f64,
    span: f64,
    turkish: jboolean,
) -> JString<'local> {
    let language = language(turkish);
    let texts: Vec<String> = serde_json::from_str(&string(&mut env, &exprs)).unwrap_or_default();
    let view = Viewport {
        center_x,
        center_y,
        span,
    }
    .clamped();
    let mut context = context();
    context.angle = engine::Angle::Radians;
    let compiled: Vec<Result<Option<engine::Expression>, String>> = texts
        .iter()
        .map(|text| {
            if text.trim().is_empty() {
                Ok(None)
            } else {
                engine::Expression::parse(text)
                    .map(Some)
                    .map_err(|error| language.text(&error.message))
            }
        })
        .collect();
    let sample = |expr: &engine::Expression, x: f64| {
        let context = Context {
            x: Some(rust_decimal::Decimal::try_from(x).ok()?),
            ..context
        };
        expr.eval(&context, &Default::default())
            .ok()?
            .number
            .to_f64()
    };
    let curves: Vec<Json> = compiled
        .iter()
        .map(|entry| match entry {
            Ok(Some(expr)) => {
                let segments: Vec<Json> = plot::sample(|x| sample(expr, x), &view, 300)
                    .iter()
                    .map(|segment| {
                        Json::Array(segment.iter().map(|&(x, y)| json!([x, y])).collect())
                    })
                    .collect();
                json!({"segments": segments})
            }
            Ok(None) => json!({"segments": []}),
            Err(error) => json!({"segments": [], "error": error}),
        })
        .collect();
    let mut points: Vec<Json> = Vec::new();
    for (i, entry) in compiled.iter().enumerate() {
        let Ok(Some(expr)) = entry else { continue };
        for x in plot::roots(|x| sample(expr, x), view.x_range(), 300) {
            points.push(json!({"curve": i, "x": x, "y": 0.0}));
        }
        for (_j, other) in compiled.iter().enumerate().skip(i + 1) {
            let Ok(Some(other)) = other else { continue };
            for x in plot::roots(
                |x| Some(sample(expr, x)? - sample(other, x)?),
                view.x_range(),
                300,
            ) {
                if let Some(y) = sample(expr, x) {
                    points.push(json!({"curve": i, "x": x, "y": y}));
                }
            }
        }
    }
    let tick_list = |min: f64, max: f64| {
        let step = plot::tick_step(max - min, 8);
        plot::ticks(min, max, step)
            .iter()
            .map(|&v| {
                let mut label = plot::tick_label(v, step);
                if language == Language::Turkish {
                    label = label.replace('.', ",");
                }
                json!({"v": v, "label": label})
            })
            .collect::<Vec<_>>()
    };
    let (x0, x1) = view.x_range();
    let (y0, y1) = view.y_range();
    let result = json!({
        "curves": curves,
        "points": points,
        "xTicks": tick_list(x0, x1),
        "yTicks": tick_list(y0, y1),
    });
    out(&mut env, result.to_string())
}

/// `RustCalc.notes(text, turkish)` — evaluate a Math notes page (one result
/// per line, with assignments, `ans` chaining and `500 usd to try` style
/// conversions) and return a JSON array of `{kind, text}` aligned with the
/// lines: kind is "note", "result" or "error".
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_hic000_ebcedcalc_RustCalc_nativeNotes<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    text: JString<'local>,
    turkish: jboolean,
) -> JString<'local> {
    let language = language(turkish);
    let text = string(&mut env, &text);
    let mut book = crate::model::Notebook::default();
    book.language = language;
    let lines = notes::evaluate(&text, &book, &Rates::load(None));
    let result: Vec<Json> = lines
        .iter()
        .map(|line| match line {
            Line::Note => json!({"kind": "note", "text": ""}),
            Line::Result(text) => json!({"kind": "result", "text": text}),
            Line::Error(text) => json!({"kind": "error", "text": text}),
        })
        .collect();
    out(&mut env, Json::Array(result).to_string())
}

trait Clamped {
    fn clamped(self) -> Viewport;
}

impl Clamped for Viewport {
    fn clamped(mut self) -> Viewport {
        self.clamp();
        self
    }
}
