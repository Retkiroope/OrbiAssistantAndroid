package com.example.orbi.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Pure Kotlin offline math evaluator, percentage helper, and bilingual (EN/FI) unit converter.
 * Zero network calls, instant results for OrbiTools and AI tool invocations.
 */
object OfflineMath {

    fun evaluate(rawInput: String): String? {
        val cleaned = rawInput.trim().trimEnd('?', '.', '!')
        if (cleaned.isEmpty()) return null

        // 1. Try unit conversion first (e.g. "100 km to miles", "72 f in c", "5 kg paunoiksi")
        convertUnits(cleaned)?.let { return it }

        // 2. Try percentage phrases ("20% of 85", "15% off 240", "20% luvusta 85")
        evalPercentage(cleaned)?.let { return it }

        // 3. Try pure arithmetic expression (must contain at least one operator or sqrt)
        evalArithmetic(cleaned)?.let { return it }

        return null
    }

    private fun evalPercentage(input: String): String? {
        val low = input.lowercase(Locale.ROOT).replace(',', '.')
        // "X% off Y" / "X prosenttia alennusta Y"
        Regex("^(?:what(?:'s| is)\\s+|paljonko\\s+on\\s+)?(\\d+(?:\\.\\d+)?)\\s*(?:%|percent|prosenttia)\\s+(?:off|discount(?:\\s+on)?|pois|alennusta(?:\\s+hinnasta)?)\\s+(\\d+(?:\\.\\d+)?)$")
            .find(low)?.let { m ->
                val pct = m.groupValues[1].toDoubleOrNull() ?: return null
                val base = m.groupValues[2].toDoubleOrNull() ?: return null
                val discount = base * (pct / 100.0)
                val finalVal = base - discount
                return "${fmt(pct)}% off ${fmt(base)} = ${fmt(finalVal)} (saved ${fmt(discount)})"
            }

        // "X% of Y" / "X prosenttia luvusta Y"
        Regex("^(?:what(?:'s| is)\\s+|paljonko\\s+on\\s+)?(\\d+(?:\\.\\d+)?)\\s*(?:%|percent|prosenttia)\\s+(?:of|luvusta|summasta)\\s+(\\d+(?:\\.\\d+)?)$")
            .find(low)?.let { m ->
                val pct = m.groupValues[1].toDoubleOrNull() ?: return null
                val base = m.groupValues[2].toDoubleOrNull() ?: return null
                val res = base * (pct / 100.0)
                return "${fmt(pct)}% of ${fmt(base)} = ${fmt(res)}"
            }
        return null
    }

    private fun convertUnits(input: String): String? {
        val low = input.lowercase(Locale.ROOT).replace(',', '.').replace("°", "")
        val pattern = Regex(
            "^(?:convert\\s+|muunna\\s+|paljonko\\s+on\\s+|what(?:'s| is)\\s+)?(-?\\d+(?:\\.\\d+)?)\\s*([a-zäöå]+(?:\\s+[a-zäöå]+)?)\\s+(?:to|in|into|as|->|→|on|kuin)\\s+([a-zäöå]+(?:\\s+[a-zäöå]+)?)$"
        )
        val match = pattern.find(low) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        val from = normalizeUnit(match.groupValues[2].trim()) ?: return null
        val to = normalizeUnit(match.groupValues[3].trim()) ?: return null
        if (from == to) return "${fmt(value)} $from = ${fmt(value)} $to"

        // Temperature
        if (from in setOf("C", "F", "K") && to in setOf("C", "F", "K")) {
            val celsius = when (from) {
                "C" -> value
                "F" -> (value - 32.0) * 5.0 / 9.0
                "K" -> value - 273.15
                else -> return null
            }
            val result = when (to) {
                "C" -> celsius
                "F" -> celsius * 9.0 / 5.0 + 32.0
                "K" -> celsius + 273.15
                else -> return null
            }
            return "${fmt(value)} °$from = ${fmt(result)} °$to"
        }

        // Linear conversion groups (factor to base unit)
        val groups = listOf(
            // Length -> meters
            mapOf(
                "mm" to 0.001,
                "cm" to 0.01,
                "m" to 1.0,
                "km" to 1000.0,
                "in" to 0.0254,
                "ft" to 0.3048,
                "yd" to 0.9144,
                "mi" to 1609.344,
            ),
            // Weight -> grams
            mapOf(
                "mg" to 0.001,
                "g" to 1.0,
                "kg" to 1000.0,
                "oz" to 28.349523125,
                "lb" to 453.59237,
                "st" to 6350.29318,
            ),
            // Volume -> liters
            mapOf(
                "ml" to 0.001,
                "dl" to 0.1,
                "l" to 1.0,
                "cup" to 0.2365882365,
                "pt" to 0.473176473,
                "gal" to 3.785411784,
            ),
            // Speed -> m/s
            mapOf(
                "km/h" to (1.0 / 3.6),
                "mph" to 0.44704,
                "m/s" to 1.0,
                "kt" to 0.514444,
            ),
        )

        for (group in groups) {
            val f1 = group[from]
            val f2 = group[to]
            if (f1 != null && f2 != null) {
                val res = value * f1 / f2
                return "${fmt(value)} $from = ${fmt(res)} $to"
            }
        }
        return null
    }

    private fun normalizeUnit(raw: String): String? = when (raw.lowercase(Locale.ROOT).trim()) {
        "c", "celsius", "celcius", "celsiusta", "celsiukseksi", "astetta" -> "C"
        "f", "fahrenheit", "fahrenheitiä", "fahrenheitiksi" -> "F"
        "k", "kelvin", "kelviniä", "kelviniksi" -> "K"
        "mm", "millimeter", "millimeters", "millimetri", "millimetriä" -> "mm"
        "cm", "centimeter", "centimeters", "sentti", "senttiä", "senttimetri", "senttimetriä", "senttimetreiksi" -> "cm"
        "m", "meter", "meters", "metre", "metres", "metri", "metriä", "metreiksi" -> "m"
        "km", "kilometer", "kilometers", "kilometre", "kilometres", "kilometri", "kilometriä", "kilometreiksi" -> "km"
        "in", "inch", "inches", "tuuma", "tuumaa", "tuumiksi" -> "in"
        "ft", "foot", "feet", "jalka", "jalkaa", "jaloiksi" -> "ft"
        "yd", "yard", "yards", "jaardi", "jaardia" -> "yd"
        "mi", "mile", "miles", "maili", "mailia", "maileiksi" -> "mi"
        "mg", "milligram", "milligrams" -> "mg"
        "g", "gram", "grams", "gramma", "grammaa", "grammoiksi" -> "g"
        "kg", "kilo", "kilos", "kilogram", "kilograms", "kiloa", "kiloiksi" -> "kg"
        "oz", "ounce", "ounces", "unssi", "unssia", "unsseiksi" -> "oz"
        "lb", "lbs", "pound", "pounds", "pauna", "paunaa", "paunoiksi" -> "lb"
        "st", "stone", "stones" -> "st"
        "ml", "milliliter", "milliliters", "millilitra", "millilitraa" -> "ml"
        "dl", "deciliter", "desilitra", "desilitraa" -> "dl"
        "l", "liter", "liters", "litre", "litres", "litra", "litraa", "litroiksi" -> "l"
        "cup", "cups", "kuppi", "kuppia" -> "cup"
        "pt", "pint", "pints" -> "pt"
        "gal", "gallon", "gallons", "gallona", "gallonaa" -> "gal"
        "kmh", "km/h", "kph" -> "km/h"
        "mph" -> "mph"
        "m/s", "ms" -> "m/s"
        "kt", "knot", "knots", "solmu", "solmua" -> "kt"
        else -> null
    }

    private fun evalArithmetic(raw: String): String? {
        var expr = raw.lowercase(Locale.ROOT)
            .replace(Regex("^(?:calculate|calc|compute|laske|paljonko\\s+on|what(?:'s| is))\\s+"), "")
            .replace(',', '.')
            .replace("×", "*")
            .replace("÷", "/")
            .replace("−", "-")
            .replace(Regex("\\b(?:times|kertaa|multiplied by)\\b"), "*")
            .replace(Regex("\\b(?:divided by|jaettuna|over)\\b"), "/")
            .replace(Regex("\\b(?:plus|ynnä)\\b"), "+")
            .replace(Regex("\\b(?:minus|miinus)\\b"), "-")
            .replace(Regex("\\b(?:to the power of|potenssiin)\\b"), "^")
            .replace(Regex("\\b(?:square root of|neliöjuuri)\\s*(\\d+(?:\\.\\d+)?)"), "sqrt($1)")
            .replace(Regex("\\s+"), "")

        // Replace 'x' used as multiply between digits (e.g. 12x4)
        expr = expr.replace(Regex("(?<=\\d)x(?=\\d)"), "*")

        // Must contain only valid math characters and at least one operator or sqrt
        if (!expr.matches(Regex("^[0-9.+\\-*/^()a-z]+$"))) return null
        if (!expr.any { it in "+-*/^" } && !expr.contains("sqrt(")) return null
        // Avoid treating plain negative numbers like "-5" as math
        if (expr.matches(Regex("^-?\\d+(?:\\.\\d+)?$"))) return null

        val parser = ExprParser(expr)
        val value = runCatching { parser.parse() }.getOrNull() ?: return null
        if (!parser.isAtEnd() || value.isNaN() || value.isInfinite()) return null
        return "$expr = ${fmt(value)}"
    }

    private fun fmt(v: Double): String {
        val rounded = v.roundToLong()
        if (abs(v - rounded.toDouble()) < 1e-9) return rounded.toString()
        val s = String.format(Locale.US, "%.4f", v).trimEnd('0').trimEnd('.')
        return s.ifEmpty { "0" }
    }

    private class ExprParser(private val s: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= s.length

        fun parse(): Double = parseAddSub()

        private fun parseAddSub(): Double {
            var left = parseMulDiv()
            while (pos < s.length) {
                when (s[pos]) {
                    '+' -> { pos++; left += parseMulDiv() }
                    '-' -> { pos++; left -= parseMulDiv() }
                    else -> break
                }
            }
            return left
        }

        private fun parseMulDiv(): Double {
            var left = parsePower()
            while (pos < s.length) {
                when (s[pos]) {
                    '*' -> { pos++; left *= parsePower() }
                    '/' -> {
                        pos++
                        val d = parsePower()
                        if (d == 0.0) error("Division by zero")
                        left /= d
                    }
                    else -> break
                }
            }
            return left
        }

        private fun parsePower(): Double {
            val base = parseUnary()
            return if (pos < s.length && s[pos] == '^') {
                pos++
                base.pow(parsePower())
            } else {
                base
            }
        }

        private fun parseUnary(): Double {
            if (pos < s.length && s[pos] == '+') { pos++; return parseUnary() }
            if (pos < s.length && s[pos] == '-') { pos++; return -parseUnary() }
            return parsePrimary()
        }

        private fun parsePrimary(): Double {
            if (s.startsWith("sqrt(", pos)) {
                pos += 5
                val v = parseAddSub()
                if (pos >= s.length || s[pos] != ')') error("Missing )")
                pos++
                return sqrt(v)
            }
            if (pos < s.length && s[pos] == '(') {
                pos++
                val v = parseAddSub()
                if (pos >= s.length || s[pos] != ')') error("Missing )")
                pos++
                return v
            }
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            if (start == pos) error("Expected number")
            return s.substring(start, pos).toDouble()
        }
    }
}
