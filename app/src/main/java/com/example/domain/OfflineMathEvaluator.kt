package com.example.domain

import kotlin.math.pow
import kotlin.math.sqrt

object OfflineMathEvaluator {

    fun tryEvaluate(rawText: String): String? {
        val cleaned = rawText.trim().lowercase()
            .replace(",", ".")
            .replace("×", "*")
            .replace("÷", "/")
            .replace(" vezes ", " * ")
            .replace(" dividido por ", " / ")
            .replace(" mais ", " + ")
            .replace(" menos ", " - ")
            .replace(" elevado a ", " ^ ")

        // Check percentage pattern: "20% de 350"
        Regex("(\\d+(?:\\.\\d+)?)\\s*%\\s*de\\s*(\\d+(?:\\.\\d+)?)").find(cleaned)?.let { match ->
            val pct = match.groupValues[1].toDoubleOrNull() ?: return null
            val base = match.groupValues[2].toDoubleOrNull() ?: return null
            return formatNumber((pct / 100.0) * base)
        }

        // Check square root pattern: "raiz quadrada de 144" or "raiz de 144"
        Regex("raiz(?:\\s+quadrada)?\\s+de\\s+(\\d+(?:\\.\\d+)?)").find(cleaned)?.let { match ->
            val value = match.groupValues[1].toDoubleOrNull() ?: return null
            return formatNumber(sqrt(value))
        }

        val expr = cleaned
            .replace(Regex("^(quanto e|quanto é|calcule|calcular|resultado de)\\s+"), "")
            .replace("?", "")
            .replace("x", "*")
            .trim()

        if (!expr.any { it in charArrayOf('+', '-', '*', '/', '^') }) return null
        if (!Regex("^[0-9.+\\-*/^()\\s]+$").matches(expr)) return null

        return runCatching {
            val result = Parser(expr).parse()
            if (result.isNaN() || result.isInfinite()) null else formatNumber(result)
        }.getOrNull()
    }

    private fun formatNumber(value: Double): String {
        return if (value % 1.0 == 0.0) {
            value.toLong().toString()
        } else {
            String.format("%.4f", value).trimEnd('0').trimEnd('.')
        }
    }

    private class Parser(private val str: String) {
        private var pos = -1
        private var ch = 0

        private fun nextChar() {
            ch = if (++pos < str.length) str[pos].code else -1
        }

        private fun eat(charToEat: Int): Boolean {
            while (ch == ' '.code) nextChar()
            if (ch == charToEat) {
                nextChar()
                return true
            }
            return false
        }

        fun parse(): Double {
            nextChar()
            val x = parseExpression()
            if (pos < str.length) throw IllegalArgumentException("Unexpected char")
            return x
        }

        private fun parseExpression(): Double {
            var x = parseTerm()
            while (true) {
                when {
                    eat('+'.code) -> x += parseTerm()
                    eat('-'.code) -> x -= parseTerm()
                    else -> return x
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                when {
                    eat('*'.code) -> x *= parseFactor()
                    eat('/'.code) -> x /= parseFactor()
                    else -> return x
                }
            }
        }

        private fun parseFactor(): Double {
            if (eat('+'.code)) return parseFactor()
            if (eat('-'.code)) return -parseFactor()

            var x: Double
            val startPos = pos
            if (eat('('.code)) {
                x = parseExpression()
                if (!eat(')'.code)) throw IllegalArgumentException("Missing ')'")
            } else if ((ch in '0'.code..'9'.code) || ch == '.'.code) {
                while ((ch in '0'.code..'9'.code) || ch == '.'.code) nextChar()
                x = str.substring(startPos, pos).toDouble()
            } else {
                throw IllegalArgumentException("Unexpected char")
            }

            if (eat('^'.code)) x = x.pow(parseFactor())
            return x
        }
    }
}
