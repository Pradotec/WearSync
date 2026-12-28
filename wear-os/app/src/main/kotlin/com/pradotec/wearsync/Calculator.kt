package com.pradotec.wearsync

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Decimal, so that 0,1 + 0,2 is 0,3. Multiplications come first, as on paper. */
object Calculator {
    private const val SIGNS = "+−×÷"
    private const val MAX = 24

    /** Adds a key to what is typed, unless that makes no sense: a sign then replaces the one before. */
    fun type(typed: String, key: Char): String = when {
        typed.length >= MAX -> typed
        key == ',' -> typed.takeLastWhile { it !in SIGNS }.let { if (',' in it) typed else if (it.isEmpty()) typed + "0," else "$typed," }
        key !in SIGNS -> typed + key
        typed.isEmpty() -> if (key == '−') "−" else ""
        typed.last() in SIGNS -> if (typed.length == 1) typed else typed.dropLast(1) + key
        else -> typed + key
    }

    /** Null when there is no result, such as a division by zero. */
    fun solve(typed: String): String? {
        val numbers = mutableListOf<BigDecimal>()
        val signs = mutableListOf<Char>()
        var number = ""
        typed.trimEnd { it in SIGNS }.forEachIndexed { index, char ->
            if (char in SIGNS && index > 0) {
                numbers += number.value() ?: return null
                signs += char
                number = ""
            } else number += if (char == '−') '-' else char
        }
        numbers += number.value() ?: return null
        var index = 0
        while (index < signs.size) {
            val sign = signs[index]
            if (sign != '×' && sign != '÷') { index++; continue }
            val right = numbers.removeAt(index + 1)
            if (sign == '÷' && right.signum() == 0) return null
            numbers[index] = if (sign == '×') numbers[index].multiply(right, PRECISION) else numbers[index].divide(right, PRECISION)
            signs.removeAt(index)
        }
        val result = signs.foldIndexed(numbers.first()) { position, sum, sign -> if (sign == '+') sum.add(numbers[position + 1], PRECISION) else sum.subtract(numbers[position + 1], PRECISION) }
        val rounded = result.round(MathContext(10, RoundingMode.HALF_UP)).stripTrailingZeros()
        val text = if (rounded.scale() in -12..12) rounded.toPlainString() else rounded.toString()
        return text.replace('.', ',').replace('-', '−')
    }

    private fun String.value() = replace(',', '.').toBigDecimalOrNull()

    private val PRECISION = MathContext(20, RoundingMode.HALF_UP)
}
