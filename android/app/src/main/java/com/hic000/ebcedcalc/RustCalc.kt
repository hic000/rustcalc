package com.hic000.ebcedcalc

/**
 * Bridge to the Rust core library (src/android_jni.rs in the desktop repo):
 * calculator engine, formula templates and ebced all compute in Rust.
 * Functions are declared on this object itself so the JNI symbols match
 * RustCalc_nativeEvaluate / _nativeFormulaList / _nativeFormulaMeta /
 * _nativeRunFormula.
 */
object RustCalc {
    init {
        System.loadLibrary("rustcalc")
    }

    /**
     * One expression against the shared state [stateJson]; returns JSON
     * {text, value, approximate, assign} formatted for the language.
     */
    external fun nativeEvaluate(expr: String, stateJson: String, turkish: Boolean): String

    /** JSON array of {id, name, category, custom} for built-in + own templates. */
    external fun nativeFormulaList(customJson: String, turkish: Boolean): String

    /** JSON {id, name, category, description, inputs[], outputs[]} for one template id. */
    external fun nativeFormulaMeta(id: String, customJson: String, turkish: Boolean): String

    /** "" when the formula JSON is valid, else the (translated) error. */
    external fun nativeValidateFormula(formulaJson: String, turkish: Boolean): String

    /**
     * JSON {inputs:[{ok,text}], outputs:[{ok,text}], detail:[lines]} for one
     * template; [valuesJson] is a JSON array of input strings.
     */
    external fun nativeRunFormula(
        id: String, valuesJson: String, stateJson: String,
        customJson: String, turkish: Boolean,
    ): String

    /** JSON array of {name, units:[{name, symbol}]} for every category. */
    external fun nativeUnitCategories(turkish: Boolean): String

    /** JSON {ok, text, all:[{name, text}]} for one conversion. */
    external fun nativeConvert(
        expr: String, category: Int, from: Int, to: Int,
        stateJson: String, turkish: Boolean,
    ): String

    /**
     * JSON {ok, pattern, dec, hex, oct, bin, grouped} or {ok:false, error}
     * for one programmer calculation; [op] is "", +, -, *, /, %, AND, OR,
     * XOR, NOT, NEG, SHL or SHR.
     */
    external fun nativeProgrammer(
        bits: Int, signed: Boolean, radix: Int,
        aText: String, bText: String, op: String, turkish: Boolean,
    ): String

    /**
     * JSON {curves:[{segments,error?}], points:[{curve,x,y}],
     * xTicks:[{v,label}], yTicks:[{v,label}]} for up to three expressions
     * of x sampled in the viewport (center/span identical on both axes).
     */
    external fun nativePlot(
        exprsJson: String, centerX: Double, centerY: Double, span: Double,
        stateJson: String, turkish: Boolean,
    ): String

    /**
     * JSON array of {kind, text} per line ("note" | "result" | "error") for
     * a Math notes page: assignments, ans chaining and conversions included.
     */
    external fun nativeNotes(text: String, stateJson: String, turkish: Boolean): String
}
