package dev.hydralauncher

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.Normalizer

private const val MAX_LENGTH = 80
private const val DIGITS = 12

/** Enough to keep rounding out of the digits shown. */
private val PRECISION = MathContext(34, RoundingMode.HALF_UP)

private fun isOperator(char: Char) = char in "+-*/%"

/** What a keyboard may put in place of the plain signs; a Japanese one writes "ー" where the minus key is. */
private fun plainSign(char: Char) = when (char) {
    '×', '✕', '✖' -> '*'
    '÷' -> '/'
    '−', '‐', '–', '—', 'ー', '―' -> '-'
    else -> char
}

/**
 * The result of a sum such as "120*3+50" or "2,980 - 20%", or null if [text] isn't one. As on a pocket
 * calculator, adding or subtracting a percentage takes it of what came before.
 */
fun calculate(text: String): String? {
    val sum = Normalizer.normalize(text, Normalizer.Form.NFKC).map(::plainSign)
        .filterNot { it.isWhitespace() || it == ',' }.joinToString("").removeSuffix("=")
    // A lone number, signed or not, has nothing to work out.
    if (sum.length > MAX_LENGTH || sum.drop(1).none(::isOperator)) return null
    return try {
        Sum(sum).result().show()
    } catch (_: ArithmeticException) {
        null
    }
}

private fun BigDecimal.show(): String {
    val rounded = round(MathContext(DIGITS, RoundingMode.HALF_UP)).stripTrailingZeros()
    if (rounded.signum() == 0) return "0"
    // Beyond this, writing out every zero is harder to read than an exponent.
    val exponent = rounded.precision() - rounded.scale() - 1
    return if (exponent in -DIGITS..DIGITS + 3) rounded.toPlainString() else rounded.toString()
}

/** Anything unexpected ends the parsing with an [ArithmeticException], just like a division by zero. */
private class Sum(private val text: String) {
    private var at = 0

    private class Value(val number: BigDecimal, val isPercentage: Boolean = false)

    fun result(): BigDecimal = terms().also { if (at != text.length) fail() }

    private fun terms(): BigDecimal {
        var total = factors().number
        while (true) {
            val sign = take('+', '-') ?: return total
            val next = factors()
            val amount = if (next.isPercentage) total.multiply(next.number, PRECISION) else next.number
            total = if (sign == '+') total.add(amount, PRECISION) else total.subtract(amount, PRECISION)
        }
    }

    private fun factors(): Value {
        var product = factor()
        while (true) {
            val sign = take('*', '/') ?: return product
            val next = factor().number
            product = Value(if (sign == '*') product.number.multiply(next, PRECISION) else product.number.divide(next, PRECISION))
        }
    }

    private fun factor(): Value {
        if (take('-') != null) return factor().let { Value(it.number.negate(), it.isPercentage) }
        val number = if (take('(') != null) terms().also { take(')') ?: fail() } else number()
        return if (take('%') != null) Value(number.movePointLeft(2), isPercentage = true) else Value(number)
    }

    private fun number(): BigDecimal {
        val digits = text.substring(at).takeWhile { it in '0'..'9' || it == '.' }
        // A leading zero belongs to a phone number or a code, not to a sum.
        if (digits.length > 1 && digits[0] == '0' && digits[1] != '.') fail()
        at += digits.length
        return digits.toBigDecimalOrNull() ?: fail()
    }

    private fun take(vararg signs: Char): Char? = text.getOrNull(at)?.takeIf { it in signs }?.also { at++ }

    private fun fail(): Nothing = throw ArithmeticException()
}
