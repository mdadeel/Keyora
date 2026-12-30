package com.keyora.ime.features

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Safe recursive-descent arithmetic evaluator for inline smartbar math (e.g. "24*15=").
 * Never uses eval or scripting engines.
 */
object InlineCalc {
    private val TOKEN_REGEX = Regex("(\\d+(?:\\.\\d+)?|[+\\-*/()])")
    private val ALLOWED = Regex("^[\\d+\\-*/().\\s]+$")
    private val TRIGGER_REGEX = Regex("([\\d+\\-*/().\\s]{3,})=$")

    fun evaluateIfTriggered(textBeforeCursor: String): String? {
        if (!textBeforeCursor.endsWith('=')) return null
        val match = TRIGGER_REGEX.find(textBeforeCursor) ?: return null
        return evaluate(match.groupValues[1].trim())
    }

    fun evaluate(expr: String): String? {
        if (!ALLOWED.matches(expr)) return null
        val tokens = TOKEN_REGEX.findAll(expr).map { it.value }.toList()
        if (tokens.size < 3) return null
        return try {
            val parser = Parser(tokens)
            val result = parser.parseExpr()
            if (parser.pos != tokens.size || !result.isFinite()) return null
            BigDecimal.valueOf(result).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        } catch (_: Exception) {
            null
        }
    }

    private class Parser(private val tokens: List<String>) {
        var pos = 0

        fun parseExpr(): Double {
            var v = parseTerm()
            while (pos < tokens.size && (tokens[pos] == "+" || tokens[pos] == "-")) {
                val op = tokens[pos++]
                val r = parseTerm()
                v = if (op == "+") v + r else v - r
            }
            return v
        }

        private fun parseTerm(): Double {
            var v = parseFactor()
            while (pos < tokens.size && (tokens[pos] == "*" || tokens[pos] == "/")) {
                val op = tokens[pos++]
                val r = parseFactor()
                v = if (op == "*") v * r else v / r
            }
            return v
        }

        private fun parseFactor(): Double {
            if (pos >= tokens.size) error("Unexpected EOF")
            return when (tokens[pos]) {
                "(" -> {
                    pos++
                    val v = parseExpr()
                    if (pos >= tokens.size || tokens[pos] != ")") error("Unclosed parenthesis")
                    pos++
                    v
                }
                "-" -> {
                    pos++
                    -parseFactor()
                }
                else -> tokens[pos++].toDouble()
            }
        }
    }
}
