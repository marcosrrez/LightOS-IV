package com.lightos.iv.command

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Unit conversions and "15% of 80". Pure, and works offline. US units where they differ. */
object Convert {
    private enum class Kind { Length, Weight, Volume, Speed, Temperature }

    private class Unit(val kind: Kind, val label: String, val factor: Double, val names: Set<String>)

    /** [Unit.factor] turns one into meters, grams, liters or meters a second. */
    private val UNITS = listOf(
        Unit(Kind.Length, "mm", 0.001, setOf("mm", "millimeter", "millimeters")),
        Unit(Kind.Length, "cm", 0.01, setOf("cm", "centimeter", "centimeters")),
        Unit(Kind.Length, "m", 1.0, setOf("m", "meter", "meters", "metro", "metros")),
        Unit(Kind.Length, "km", 1000.0, setOf("km", "kilometer", "kilometers", "kilometro", "kilometros", "kilómetros")),
        Unit(Kind.Length, "in", 0.0254, setOf("in", "inch", "inches", "pulgada", "pulgadas")),
        Unit(Kind.Length, "ft", 0.3048, setOf("ft", "foot", "feet", "pie", "pies")),
        Unit(Kind.Length, "yd", 0.9144, setOf("yd", "yard", "yards")),
        Unit(Kind.Length, "miles", 1609.344, setOf("mi", "mile", "miles", "milla", "millas")),
        Unit(Kind.Weight, "g", 1.0, setOf("g", "gram", "grams", "gramo", "gramos")),
        Unit(Kind.Weight, "kg", 1000.0, setOf("kg", "kilo", "kilos", "kilogram", "kilograms")),
        Unit(Kind.Weight, "oz", 28.349523125, setOf("oz", "ounce", "ounces", "onza", "onzas")),
        Unit(Kind.Weight, "lb", 453.59237, setOf("lb", "lbs", "pound", "pounds", "libra", "libras")),
        Unit(Kind.Volume, "ml", 0.001, setOf("ml", "milliliter", "milliliters")),
        Unit(Kind.Volume, "L", 1.0, setOf("l", "liter", "liters", "litro", "litros")),
        Unit(Kind.Volume, "US cups", 0.2365882365, setOf("cup", "cups", "taza", "tazas")),
        Unit(Kind.Volume, "US gal", 3.785411784, setOf("gal", "gallon", "gallons", "galon", "galones")),
        Unit(Kind.Speed, "mph", 0.44704, setOf("mph")),
        Unit(Kind.Speed, "km/h", 1 / 3.6, setOf("kmh", "kph", "km/h")),
        Unit(Kind.Temperature, "°C", 0.0, setOf("c", "°c", "celsius")),
        Unit(Kind.Temperature, "°F", 0.0, setOf("f", "°f", "fahrenheit")),
    )

    private val CONVERSION = Regex(
        "^(?:convert\\s+)?(-?\\d+(?:\\.\\d+)?)\\s*([\\p{L}°/]+)\\s+(?:to|in|into|a|en)\\s+([\\p{L}°/]+)$",
        RegexOption.IGNORE_CASE,
    )
    private val PERCENT = Regex("^(\\d+(?:\\.\\d+)?)\\s*%\\s*(?:of|de)\\s+(\\d+(?:\\.\\d+)?)$", RegexOption.IGNORE_CASE)

    fun evaluate(input: String): String? {
        val s = input.trim()
        if (s.length > 60) return null
        PERCENT.matchEntire(s)?.let { m ->
            val (part, whole) = m.destructured
            return MathEval.format(BigDecimal(part).multiply(BigDecimal(whole)).movePointLeft(2))
        }
        val (amount, fromName, toName) = CONVERSION.matchEntire(s)?.destructured ?: return null
        val from = find(fromName) ?: return null
        val to = find(toName) ?: return null
        if (from.kind != to.kind || from === to) return null
        val value = amount.toDouble()
        val result = when {
            from.kind != Kind.Temperature -> value * from.factor / to.factor
            from.label == "°C" -> value * 9 / 5 + 32
            else -> (value - 32) * 5 / 9
        }
        val rounded = BigDecimal(result).round(MathContext(6, RoundingMode.HALF_EVEN))
        return "${MathEval.format(rounded)} ${to.label}"
    }

    private fun find(name: String) = name.lowercase().let { n -> UNITS.firstOrNull { n in it.names } }
}
