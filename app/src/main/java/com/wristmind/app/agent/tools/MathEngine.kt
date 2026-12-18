package com.wristmind.app.agent.tools

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

/**
 * Deterministic high-precision math and unit conversion engine.
 *
 * Uses a pure Kotlin tokenizer and recursive-descent parser with bounded recursion depth
 * and bounded integer exponents/factorials to prevent resource exhaustion on adversarial inputs.
 */
object MathEngine {

    private const val MAX_DEPTH = 64
    private const val MAX_FACTORIAL = 170
    private const val MAX_COMBINATORIC_N = 1_000
    private const val MAX_EXPONENT = 10_000
    private const val MAX_BASE_CONVERSION_BITS = 1_024
    private const val MAX_EXACT_POWER_DIGITS = 20_000
    private const val MAX_INTEGER_OP_DIGITS = 1_000

    private val PI_BD = BigDecimal("3.141592653589793238462643383279502884")
    private val E_BD = BigDecimal("2.718281828459045235360287471352662498")
    private val TAU_BD = BigDecimal("6.283185307179586476925286766559005768")
    private val PHI_BD = BigDecimal("1.618033988749894848204586834365638118")

    private val CONSTANTS: Map<String, BigDecimal> = mapOf(
        "pi" to PI_BD,
        "e" to E_BD,
        "tau" to TAU_BD,
        "phi" to PHI_BD
    )

    private enum class UnitCategory {
        LENGTH, MASS, TEMPERATURE, TIME, SPEED, DATA, AREA, ANGLE
    }

    private data class LinearUnit(
        val category: UnitCategory,
        val num: BigDecimal,
        val den: BigDecimal = BigDecimal.ONE
    )

    private val LINEAR_UNITS: Map<String, LinearUnit> = mapOf(
        // Length (base: m)
        "mm" to LinearUnit(UnitCategory.LENGTH, BigDecimal("0.001")),
        "cm" to LinearUnit(UnitCategory.LENGTH, BigDecimal("0.01")),
        "m" to LinearUnit(UnitCategory.LENGTH, BigDecimal.ONE),
        "km" to LinearUnit(UnitCategory.LENGTH, BigDecimal("1000")),
        "in" to LinearUnit(UnitCategory.LENGTH, BigDecimal("0.0254")),
        "ft" to LinearUnit(UnitCategory.LENGTH, BigDecimal("0.3048")),
        "yd" to LinearUnit(UnitCategory.LENGTH, BigDecimal("0.9144")),
        "mi" to LinearUnit(UnitCategory.LENGTH, BigDecimal("1609.344")),

        // Mass (base: g)
        "mg" to LinearUnit(UnitCategory.MASS, BigDecimal("0.001")),
        "g" to LinearUnit(UnitCategory.MASS, BigDecimal.ONE),
        "kg" to LinearUnit(UnitCategory.MASS, BigDecimal("1000")),
        "t" to LinearUnit(UnitCategory.MASS, BigDecimal("1000000")),
        "lb" to LinearUnit(UnitCategory.MASS, BigDecimal("453.59237")),
        "oz" to LinearUnit(UnitCategory.MASS, BigDecimal("28.349523125")),

        // Time (base: s)
        "ms" to LinearUnit(UnitCategory.TIME, BigDecimal("0.001")),
        "s" to LinearUnit(UnitCategory.TIME, BigDecimal.ONE),
        "min" to LinearUnit(UnitCategory.TIME, BigDecimal("60")),
        "h" to LinearUnit(UnitCategory.TIME, BigDecimal("3600")),
        "d" to LinearUnit(UnitCategory.TIME, BigDecimal("86400")),

        // Speed (base: m/s)
        "m/s" to LinearUnit(UnitCategory.SPEED, BigDecimal.ONE),
        "km/h" to LinearUnit(UnitCategory.SPEED, BigDecimal("5"), BigDecimal("18")),
        "mph" to LinearUnit(UnitCategory.SPEED, BigDecimal("1609.344"), BigDecimal("3600")),

        // Data (base: b, binary 1024 multiples)
        "b" to LinearUnit(UnitCategory.DATA, BigDecimal.ONE),
        "kb" to LinearUnit(UnitCategory.DATA, BigDecimal("1024")),
        "mb" to LinearUnit(UnitCategory.DATA, BigDecimal("1048576")),
        "gb" to LinearUnit(UnitCategory.DATA, BigDecimal("1073741824")),
        "tb" to LinearUnit(UnitCategory.DATA, BigDecimal("1099511627776")),

        // Area (base: m2)
        "cm2" to LinearUnit(UnitCategory.AREA, BigDecimal("0.0001")),
        "m2" to LinearUnit(UnitCategory.AREA, BigDecimal.ONE),
        "km2" to LinearUnit(UnitCategory.AREA, BigDecimal("1000000")),
        "ha" to LinearUnit(UnitCategory.AREA, BigDecimal("10000")),

        // Angle (base: deg)
        "deg" to LinearUnit(UnitCategory.ANGLE, BigDecimal.ONE),
        "rad" to LinearUnit(UnitCategory.ANGLE, BigDecimal("180"), PI_BD)
    )

    private val TEMPERATURE_UNITS = setOf("c", "f", "k")

    fun evaluate(expression: String, precision: Int = 12): Result<String> = runCatching {
        if (expression.isBlank()) {
            throw IllegalArgumentException("Expression cannot be blank")
        }
        val mc = MathContext(precision.coerceIn(1, 34))
        val tokens = Tokenizer(expression).tokenize()
        val parser = Parser(tokens, mc)
        val result = parser.parse()
        formatResult(result, mc)
    }

    private fun formatResult(value: ExprValue, mc: MathContext): String = when (value) {
        is ExprValue.Formatted -> value.text
        is ExprValue.UnitLiteral -> throw IllegalArgumentException(
            "Unexpected unit literal '${value.unit}' outside convert()"
        )
        is ExprValue.Num -> formatBigDecimal(value.value, value.exact, mc)
    }

    private fun adjustedExponent(value: BigDecimal): Long {
        if (value.compareTo(BigDecimal.ZERO) == 0) return 0L
        val stripped = value.stripTrailingZeros()
        return stripped.precision().toLong() - stripped.scale().toLong() - 1L
    }

    private fun formatBigDecimal(raw: BigDecimal, exact: Boolean, mc: MathContext): String {
        if (raw.compareTo(BigDecimal.ZERO) == 0) {
            return "0"
        }
        val rounded = if (exact) raw else raw.round(mc)
        val stripped = rounded.stripTrailingZeros()
        val exp = stripped.precision().toLong() - stripped.scale().toLong() - 1L
        return if (exp > 50L || exp < -20L) {
            stripped.round(mc).stripTrailingZeros().toString()
        } else {
            stripped.toPlainString()
        }
    }

    private sealed interface ExprValue {
        data class Num(val value: BigDecimal, val exact: Boolean = true) : ExprValue
        data class Formatted(val text: String) : ExprValue
        data class UnitLiteral(val unit: String) : ExprValue
    }

    private enum class TokenType {
        NUMBER, IDENT, STRING,
        PLUS, MINUS, MUL, DIV, MOD, POW,
        LPAREN, RPAREN, COMMA,
        EOF
    }

    private data class Token(
        val type: TokenType,
        val lexeme: String,
        val position: Int
    )

    private class Tokenizer(private val input: String) {
        private var index = 0

        fun tokenize(): List<Token> {
            val tokens = ArrayList<Token>()
            while (index < input.length) {
                val ch = input[index]
                when {
                    ch.isWhitespace() -> index++
                    ch == '+' -> addSingle(tokens, TokenType.PLUS, "+")
                    ch == '-' -> addSingle(tokens, TokenType.MINUS, "-")
                    ch == '*' -> addSingle(tokens, TokenType.MUL, "*")
                    ch == '/' -> addSingle(tokens, TokenType.DIV, "/")
                    ch == '%' -> addSingle(tokens, TokenType.MOD, "%")
                    ch == '^' -> addSingle(tokens, TokenType.POW, "^")
                    ch == '(' -> addSingle(tokens, TokenType.LPAREN, "(")
                    ch == ')' -> addSingle(tokens, TokenType.RPAREN, ")")
                    ch == ',' -> addSingle(tokens, TokenType.COMMA, ",")
                    ch == '\'' || ch == '"' -> tokens.add(readString(ch))
                    ch.isDigit() || ch == '.' -> tokens.add(readNumber())
                    ch.isLetter() || ch == '_' -> tokens.add(readIdentifier())
                    else -> throw IllegalArgumentException(
                        "Unexpected character '$ch' at position $index"
                    )
                }
            }
            tokens.add(Token(TokenType.EOF, "", index))
            return tokens
        }

        private fun addSingle(tokens: MutableList<Token>, type: TokenType, lexeme: String) {
            tokens.add(Token(type, lexeme, index))
            index++
        }

        private fun readString(quote: Char): Token {
            val start = index
            index++ // skip opening quote
            val sb = StringBuilder()
            while (index < input.length && input[index] != quote) {
                sb.append(input[index])
                index++
            }
            if (index >= input.length) {
                throw IllegalArgumentException("Unterminated string literal at position $start")
            }
            index++ // skip closing quote
            return Token(TokenType.STRING, sb.toString(), start)
        }

        private fun readNumber(): Token {
            val start = index
            if (input[index] == '0' && index + 1 < input.length) {
                val prefix = input[index + 1]
                if (prefix == 'x' || prefix == 'X') {
                    return readRadixNumber(start, 16) { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
                }
                if (prefix == 'b' || prefix == 'B') {
                    return readRadixNumber(start, 2) { it == '0' || it == '1' }
                }
            }

            var hasDot = false
            while (index < input.length) {
                val c = input[index]
                if (c.isDigit()) {
                    index++
                } else if (c == '.' && !hasDot) {
                    hasDot = true
                    index++
                } else {
                    break
                }
            }

            val mantissa = input.substring(start, index)
            if (mantissa == ".") {
                throw IllegalArgumentException("Invalid number '.' at position $start")
            }

            if (index < input.length && (input[index] == 'e' || input[index] == 'E')) {
                val expPos = index
                index++
                if (index < input.length && (input[index] == '+' || input[index] == '-')) {
                    index++
                }
                val digitsStart = index
                while (index < input.length && input[index].isDigit()) {
                    index++
                }
                if (digitsStart == index) {
                    throw IllegalArgumentException("Invalid exponent in number at position $expPos")
                }
            }

            return Token(TokenType.NUMBER, input.substring(start, index), start)
        }

        private fun readRadixNumber(
            start: Int,
            radix: Int,
            predicate: (Char) -> Boolean
        ): Token {
            index += 2 // skip 0x / 0b
            val digitsStart = index
            while (index < input.length && predicate(input[index])) {
                index++
            }
            if (digitsStart == index) {
                throw IllegalArgumentException("Invalid base-$radix literal at position $start")
            }
            val digits = input.substring(digitsStart, index)
            if (digits.length > MAX_EXACT_POWER_DIGITS) {
                throw IllegalArgumentException("Base-$radix literal exceeds maximum length ($MAX_EXACT_POWER_DIGITS)")
            }
            val decimalStr = BigInteger(digits, radix).toString()
            return Token(TokenType.NUMBER, decimalStr, start)
        }

        private fun readIdentifier(): Token {
            val start = index
            while (index < input.length && (input[index].isLetterOrDigit() || input[index] == '_')) {
                index++
            }
            return Token(TokenType.IDENT, input.substring(start, index), start)
        }
    }

    private class Parser(
        private val tokens: List<Token>,
        private val mc: MathContext
    ) {
        private var pos = 0
        private var depth = 0

        fun parse(): ExprValue {
            val result = parseExpression()
            val trailing = peek()
            if (trailing.type != TokenType.EOF) {
                throw IllegalArgumentException(
                    "Unexpected token '${trailing.lexeme}' at position ${trailing.position}"
                )
            }
            return result
        }

        private fun enterDepth() {
            depth++
            if (depth > MAX_DEPTH) {
                throw IllegalArgumentException(
                    "Expression exceeds maximum recursion depth ($MAX_DEPTH)"
                )
            }
        }

        private fun exitDepth() {
            depth--
        }

        private fun peek(): Token = tokens[pos]

        private fun advance(): Token {
            val current = tokens[pos]
            if (pos < tokens.lastIndex) pos++
            return current
        }

        private fun match(type: TokenType): Boolean {
            if (peek().type == type) {
                advance()
                return true
            }
            return false
        }

        private fun expect(type: TokenType, description: String): Token {
            val tok = peek()
            if (tok.type != type) {
                throw IllegalArgumentException(
                    "Expected $description, found '${tok.lexeme.ifEmpty { "end of expression" }}' at position ${tok.position}"
                )
            }
            return advance()
        }

        private fun parseExpression(): ExprValue {
            enterDepth()
            try {
                var left = parseTerm()
                while (peek().type == TokenType.PLUS || peek().type == TokenType.MINUS) {
                    val op = advance().type
                    val right = parseTerm()
                    val a = left.requireNumValue("binary '$op'")
                    val b = right.requireNumValue("binary '$op'")
                    left = if (op == TokenType.PLUS) addCleanly(a, b) else subtractCleanly(a, b)
                }
                return left
            } finally {
                exitDepth()
            }
        }

        private fun parseTerm(): ExprValue {
            var left = parsePower()
            while (
                peek().type == TokenType.MUL ||
                peek().type == TokenType.DIV ||
                peek().type == TokenType.MOD
            ) {
                val op = advance().type
                val right = parsePower()
                val opLabel = "operator '${op.name.lowercase()}'"
                val a = left.requireNumValue(opLabel)
                val b = right.requireNumValue(opLabel)
                left = when (op) {
                    TokenType.MUL -> multiplyCleanly(a, b)
                    TokenType.DIV -> {
                        if (b.value.compareTo(BigDecimal.ZERO) == 0) {
                            throw ArithmeticException("Division by zero")
                        }
                        divideCleanly(a, b)
                    }
                    TokenType.MOD -> moduloCleanly(a, b)
                    else -> error("Unreachable")
                }
            }
            return left
        }

        private fun parsePower(): ExprValue {
            enterDepth()
            try {
                val base = parseUnary()
                if (match(TokenType.POW)) {
                    val exponent = parsePower()
                    val a = base.requireNumValue("exponentiation")
                    val b = exponent.requireNumValue("exponentiation")
                    return computePower(a, b)
                }
                return base
            } finally {
                exitDepth()
            }
        }

        private fun parseUnary(): ExprValue {
            enterDepth()
            try {
                return when (peek().type) {
                    TokenType.PLUS -> {
                        advance()
                        parseUnary().requireNumValue("unary '+'")
                    }
                    TokenType.MINUS -> {
                        advance()
                        val num = parseUnary().requireNumValue("unary '-'")
                        ExprValue.Num(num.value.negate(), exact = num.exact)
                    }
                    else -> parsePrimary()
                }
            } finally {
                exitDepth()
            }
        }

        private fun parsePrimary(): ExprValue {
            val tok = peek()
            return when (tok.type) {
                TokenType.NUMBER -> {
                    advance()
                    val bd = tok.lexeme.toBigDecimalOrNull()
                        ?: throw IllegalArgumentException("Invalid number '${tok.lexeme}' at position ${tok.position}")
                    ExprValue.Num(bd, exact = true)
                }
                TokenType.STRING -> {
                    advance()
                    ExprValue.UnitLiteral(tok.lexeme)
                }
                TokenType.LPAREN -> {
                    advance()
                    val inner = parseExpression()
                    expect(TokenType.RPAREN, "')'")
                    inner
                }
                TokenType.IDENT -> {
                    advance()
                    val name = tok.lexeme.lowercase()
                    if (match(TokenType.LPAREN)) {
                        val args = parseArgList()
                        evaluateFunction(name, args)
                    } else {
                        val constant = CONSTANTS[name]
                            ?: throw IllegalArgumentException(
                                "Unknown identifier '${tok.lexeme}' at position ${tok.position}"
                            )
                        ExprValue.Num(constant, exact = false)
                    }
                }
                else -> throw IllegalArgumentException(
                    "Unexpected token '${tok.lexeme.ifEmpty { "end of expression" }}' at position ${tok.position}"
                )
            }
        }

        private fun parseArgList(): List<ExprValue> {
            val args = ArrayList<ExprValue>()
            if (match(TokenType.RPAREN)) {
                return args
            }
            while (true) {
                args.add(parseExpression())
                if (!match(TokenType.COMMA)) {
                    break
                }
            }
            expect(TokenType.RPAREN, "')'")
            return args
        }

        private fun addCleanly(a: ExprValue.Num, b: ExprValue.Num): ExprValue.Num {
            val scaleDiff = abs(a.value.scale().toLong() - b.value.scale().toLong())
            return if (scaleDiff > MAX_EXACT_POWER_DIGITS) {
                ExprValue.Num(a.value.add(b.value, mc), exact = false)
            } else {
                ExprValue.Num(a.value.add(b.value), exact = a.exact && b.exact)
            }
        }

        private fun subtractCleanly(a: ExprValue.Num, b: ExprValue.Num): ExprValue.Num {
            val scaleDiff = abs(a.value.scale().toLong() - b.value.scale().toLong())
            return if (scaleDiff > MAX_EXACT_POWER_DIGITS) {
                ExprValue.Num(a.value.subtract(b.value, mc), exact = false)
            } else {
                ExprValue.Num(a.value.subtract(b.value), exact = a.exact && b.exact)
            }
        }

        private fun multiplyCleanly(a: ExprValue.Num, b: ExprValue.Num): ExprValue.Num =
            if (a.value.precision().toLong() + b.value.precision().toLong() > MAX_EXACT_POWER_DIGITS) {
                ExprValue.Num(a.value.multiply(b.value, mc), exact = false)
            } else {
                ExprValue.Num(a.value.multiply(b.value), exact = a.exact && b.exact)
            }

        private fun divideCleanly(a: ExprValue.Num, b: ExprValue.Num): ExprValue.Num =
            try {
                ExprValue.Num(a.value.divide(b.value), exact = a.exact && b.exact)
            } catch (_: ArithmeticException) {
                ExprValue.Num(a.value.divide(b.value, mc), exact = false)
            }

        private fun divideBigDecimalCleanly(a: BigDecimal, b: BigDecimal): Pair<BigDecimal, Boolean> =
            try {
                a.divide(b) to true
            } catch (_: ArithmeticException) {
                a.divide(b, mc) to false
            }

        private fun moduloCleanly(a: ExprValue.Num, b: ExprValue.Num): ExprValue.Num {
            if (b.value.compareTo(BigDecimal.ZERO) == 0) {
                throw ArithmeticException("Modulo by zero")
            }
            if (a.value.abs() < b.value.abs()) {
                return a
            }
            val scaleDiff = abs(a.value.scale().toLong() - b.value.scale().toLong())
            val magDiff = adjustedExponent(a.value) - adjustedExponent(b.value)
            if (scaleDiff > MAX_EXACT_POWER_DIGITS || magDiff > MAX_EXACT_POWER_DIGITS) {
                throw IllegalArgumentException(
                    "Modulo operands exceed maximum exact magnitude/scale difference ($MAX_EXACT_POWER_DIGITS)"
                )
            }
            return ExprValue.Num(a.value.remainder(b.value), exact = a.exact && b.exact)
        }

        private fun computePower(baseArg: ExprValue.Num, expArg: ExprValue.Num): ExprValue.Num {
            val base = baseArg.value
            val exponent = expArg.value
            val maxExpBd = BigDecimal(MAX_EXPONENT)
            if (exponent.abs() > maxExpBd) {
                throw IllegalArgumentException(
                    "Exponent out of bounds: |$exponent| exceeds limit $MAX_EXPONENT"
                )
            }
            val strippedExp = exponent.stripTrailingZeros()
            if (strippedExp.scale() <= 0) {
                val expInt = strippedExp.intValueExact()
                if (expInt == 0) {
                    return ExprValue.Num(BigDecimal.ONE, exact = true)
                }
                if (expInt > 0) {
                    return if (base.precision().toLong() * expInt <= MAX_EXACT_POWER_DIGITS) {
                        ExprValue.Num(base.pow(expInt), exact = baseArg.exact && expArg.exact)
                    } else {
                        ExprValue.Num(base.pow(expInt, mc), exact = false)
                    }
                }
                // expInt < 0
                if (base.compareTo(BigDecimal.ZERO) == 0) {
                    throw ArithmeticException("Zero cannot be raised to a negative power")
                }
                val posExp = -expInt
                val denomExact = base.precision().toLong() * posExp <= MAX_EXACT_POWER_DIGITS
                val denom = if (denomExact) base.pow(posExp) else base.pow(posExp, mc)
                val (quotient, divExact) = divideBigDecimalCleanly(BigDecimal.ONE, denom)
                return ExprValue.Num(quotient, exact = baseArg.exact && expArg.exact && denomExact && divExact)
            }
            val res = base.toDouble().pow(exponent.toDouble())
            return ExprValue.Num(doubleToBigDecimal(res, "pow"), exact = false)
        }

        private fun doubleToBigDecimal(value: Double, opName: String): BigDecimal {
            if (!value.isFinite()) {
                throw ArithmeticException("Operation '$opName' produced an undefined or infinite result")
            }
            return BigDecimal(value, mc)
        }

        private fun evaluateFunction(name: String, args: List<ExprValue>): ExprValue = when (name) {
            // 1-arg transcendental & numeric
            "sin" -> unaryDouble(name, args) { sin(it) }
            "cos" -> unaryDouble(name, args) { cos(it) }
            "tan" -> unaryDouble(name, args) { tan(it) }
            "asin" -> unaryDouble(name, args) {
                require(it in -1.0..1.0) { "asin domain is [-1, 1]" }
                asin(it)
            }
            "acos" -> unaryDouble(name, args) {
                require(it in -1.0..1.0) { "acos domain is [-1, 1]" }
                acos(it)
            }
            "atan" -> unaryDouble(name, args) { atan(it) }
            "sinh" -> unaryDouble(name, args) { sinh(it) }
            "cosh" -> unaryDouble(name, args) { cosh(it) }
            "tanh" -> unaryDouble(name, args) { tanh(it) }
            "rad" -> unaryDouble(name, args) { Math.toRadians(it) }
            "deg" -> unaryDouble(name, args) { Math.toDegrees(it) }
            "sqrt" -> unaryDouble(name, args) {
                require(it >= 0.0) { "sqrt requires a non-negative argument" }
                sqrt(it)
            }
            "cbrt" -> unaryDouble(name, args) { cbrt(it) }
            "exp" -> unaryDouble(name, args) { exp(it) }
            "ln" -> unaryDouble(name, args) {
                require(it > 0.0) { "ln requires a positive argument" }
                ln(it)
            }
            "log10" -> unaryDouble(name, args) {
                require(it > 0.0) { "log10 requires a positive argument" }
                log10(it)
            }
            "log2" -> unaryDouble(name, args) {
                require(it > 0.0) { "log2 requires a positive argument" }
                ln(it) / ln(2.0)
            }
            "log" -> when (args.size) {
                1 -> unaryDouble(name, args) {
                    require(it > 0.0) { "log requires a positive argument" }
                    log10(it)
                }
                2 -> {
                    val x = args[0].requireNumValue("log").value.toDouble()
                    val base = args[1].requireNumValue("log").value.toDouble()
                    require(x > 0.0 && base > 0.0 && base != 1.0) {
                        "log(x, base) requires x > 0, base > 0, base != 1"
                    }
                    ExprValue.Num(doubleToBigDecimal(ln(x) / ln(base), name), exact = false)
                }
                else -> throw IllegalArgumentException("log expects 1 or 2 arguments, got ${args.size}")
            }
            "abs" -> {
                requireArgCount(name, args, 1)
                val arg = args[0].requireNumValue(name)
                ExprValue.Num(arg.value.abs(), exact = arg.exact)
            }
            "floor" -> {
                requireArgCount(name, args, 1)
                roundScaleZero(args[0].requireNumValue(name), RoundingMode.FLOOR)
            }
            "ceil" -> {
                requireArgCount(name, args, 1)
                roundScaleZero(args[0].requireNumValue(name), RoundingMode.CEILING)
            }
            "round" -> {
                requireArgCount(name, args, 1)
                roundScaleZero(args[0].requireNumValue(name), RoundingMode.HALF_UP)
            }
            "sign" -> {
                requireArgCount(name, args, 1)
                val arg = args[0].requireNumValue(name)
                ExprValue.Num(BigDecimal(arg.value.signum()), exact = true)
            }

            // 2-arg / variadic numeric
            "atan2" -> {
                requireArgCount(name, args, 2)
                val y = args[0].requireNumValue(name).value.toDouble()
                val x = args[1].requireNumValue(name).value.toDouble()
                ExprValue.Num(doubleToBigDecimal(atan2(y, x), name), exact = false)
            }
            "pow" -> {
                requireArgCount(name, args, 2)
                computePower(args[0].requireNumValue(name), args[1].requireNumValue(name))
            }
            "min" -> {
                require(args.isNotEmpty()) { "min expects at least 1 argument" }
                val nums = args.map { it.requireNumValue(name) }
                nums.reduce { acc, v -> if (acc.value <= v.value) acc else v }
            }
            "max" -> {
                require(args.isNotEmpty()) { "max expects at least 1 argument" }
                val nums = args.map { it.requireNumValue(name) }
                nums.reduce { acc, v -> if (acc.value >= v.value) acc else v }
            }

            // Combinatorics & integer ops
            "fact" -> {
                requireArgCount(name, args, 1)
                val n = args[0].requireInt(name, maxDigits = 10)
                if (n < BigInteger.ZERO || n > BigInteger.valueOf(MAX_FACTORIAL.toLong())) {
                    throw IllegalArgumentException("fact(n) requires an integer 0 <= n <= $MAX_FACTORIAL")
                }
                ExprValue.Num(BigDecimal(factorial(n.toInt())), exact = true)
            }
            "ncr" -> {
                requireArgCount(name, args, 2)
                val n = args[0].requireInt(name, maxDigits = 10)
                val r = args[1].requireInt(name, maxDigits = 10)
                validateCombinatoricsBounds(name, n, r)
                ExprValue.Num(BigDecimal(combinations(n.toInt(), r.toInt())), exact = true)
            }
            "npr" -> {
                requireArgCount(name, args, 2)
                val n = args[0].requireInt(name, maxDigits = 10)
                val r = args[1].requireInt(name, maxDigits = 10)
                validateCombinatoricsBounds(name, n, r)
                ExprValue.Num(BigDecimal(permutations(n.toInt(), r.toInt())), exact = true)
            }
            "gcd" -> {
                requireArgCount(name, args, 2)
                val a = args[0].requireInt(name, maxDigits = MAX_INTEGER_OP_DIGITS)
                val b = args[1].requireInt(name, maxDigits = MAX_INTEGER_OP_DIGITS)
                ExprValue.Num(BigDecimal(a.gcd(b)), exact = true)
            }
            "lcm" -> {
                requireArgCount(name, args, 2)
                val a = args[0].requireInt(name, maxDigits = MAX_INTEGER_OP_DIGITS).abs()
                val b = args[1].requireInt(name, maxDigits = MAX_INTEGER_OP_DIGITS).abs()
                val result = if (a == BigInteger.ZERO || b == BigInteger.ZERO) {
                    BigInteger.ZERO
                } else {
                    a.divide(a.gcd(b)).multiply(b)
                }
                ExprValue.Num(BigDecimal(result), exact = true)
            }

            // Base conversions
            "tohex" -> formatRadix(name, args, 16, "0x", uppercase = true)
            "tobin" -> formatRadix(name, args, 2, "0b", uppercase = false)
            "tooct" -> formatRadix(name, args, 8, "0o", uppercase = false)

            // Unit conversion
            "convert" -> {
                requireArgCount(name, args, 3)
                val value = args[0].requireNumValue(name)
                val fromUnit = args[1].requireUnit(name)
                val toUnit = args[2].requireUnit(name)
                convertUnits(value, fromUnit, toUnit)
            }

            else -> throw IllegalArgumentException("Unknown function '$name'")
        }

        private inline fun unaryDouble(
            name: String,
            args: List<ExprValue>,
            fn: (Double) -> Double
        ): ExprValue {
            requireArgCount(name, args, 1)
            val x = args[0].requireNumValue(name).value.toDouble()
            return ExprValue.Num(doubleToBigDecimal(fn(x), name), exact = false)
        }

        private fun roundScaleZero(arg: ExprValue.Num, mode: RoundingMode): ExprValue.Num {
            val bd = arg.value
            if (bd.scale() <= 0) {
                return arg
            }
            val adjExp = adjustedExponent(bd)
            if (bd.scale().toLong() > MAX_EXACT_POWER_DIGITS && adjExp < -1L) {
                val result = when (mode) {
                    RoundingMode.FLOOR -> if (bd.signum() < 0) BigDecimal.valueOf(-1) else BigDecimal.ZERO
                    RoundingMode.CEILING -> if (bd.signum() > 0) BigDecimal.ONE else BigDecimal.ZERO
                    RoundingMode.HALF_UP -> BigDecimal.ZERO
                    else -> error("Unsupported rounding mode $mode")
                }
                return ExprValue.Num(result, exact = arg.exact)
            }
            if (bd.scale().toLong() > MAX_EXACT_POWER_DIGITS) {
                throw IllegalArgumentException("Argument scale exceeds limit ($MAX_EXACT_POWER_DIGITS)")
            }
            return ExprValue.Num(bd.setScale(0, mode), exact = arg.exact)
        }

        private fun formatRadix(
            name: String,
            args: List<ExprValue>,
            radix: Int,
            prefix: String,
            uppercase: Boolean
        ): ExprValue {
            requireArgCount(name, args, 1)
            val n = args[0].requireInt(name, maxDigits = 310)
            if (n.bitLength() > MAX_BASE_CONVERSION_BITS) {
                throw IllegalArgumentException(
                    "$name input exceeds maximum bit width ($MAX_BASE_CONVERSION_BITS)"
                )
            }
            val sign = if (n < BigInteger.ZERO) "-" else ""
            val digitsRaw = n.abs().toString(radix)
            val digits = if (uppercase) digitsRaw.uppercase() else digitsRaw
            return ExprValue.Formatted("$sign$prefix$digits")
        }

        private fun convertUnits(valueArg: ExprValue.Num, rawFrom: String, rawTo: String): ExprValue.Num {
            val from = rawFrom.trim().lowercase()
            val to = rawTo.trim().lowercase()

            if (from in TEMPERATURE_UNITS || to in TEMPERATURE_UNITS) {
                if (from !in TEMPERATURE_UNITS || to !in TEMPERATURE_UNITS) {
                    throw IllegalArgumentException("Incompatible unit categories: '$from' cannot be converted to '$to'")
                }
                if (from == to) return valueArg
                val thirtyTwo = ExprValue.Num(BigDecimal(32), exact = true)
                val five = ExprValue.Num(BigDecimal(5), exact = true)
                val nine = ExprValue.Num(BigDecimal(9), exact = true)
                val kelvinOffset = ExprValue.Num(BigDecimal("273.15"), exact = true)
                val celsius = when (from) {
                    "c" -> valueArg
                    "f" -> divideCleanly(multiplyCleanly(subtractCleanly(valueArg, thirtyTwo), five), nine)
                    "k" -> subtractCleanly(valueArg, kelvinOffset)
                    else -> error("Unreachable")
                }
                return when (to) {
                    "c" -> celsius
                    "f" -> addCleanly(divideCleanly(multiplyCleanly(celsius, nine), five), thirtyTwo)
                    "k" -> addCleanly(celsius, kelvinOffset)
                    else -> error("Unreachable")
                }
            }

            val fromUnit = LINEAR_UNITS[from]
                ?: throw IllegalArgumentException("Unknown unit '$rawFrom'")
            val toUnit = LINEAR_UNITS[to]
                ?: throw IllegalArgumentException("Unknown unit '$rawTo'")
            if (fromUnit.category != toUnit.category) {
                throw IllegalArgumentException(
                    "Incompatible unit categories: '$from' (${fromUnit.category.name.lowercase()}) " +
                        "cannot be converted to '$to' (${toUnit.category.name.lowercase()})"
                )
            }
            if (from == to) return valueArg
            val isExactRatio = fromUnit.category != UnitCategory.ANGLE
            val fromNum = ExprValue.Num(fromUnit.num, exact = isExactRatio)
            val fromDen = ExprValue.Num(fromUnit.den, exact = isExactRatio)
            val toNum = ExprValue.Num(toUnit.num, exact = isExactRatio)
            val toDen = ExprValue.Num(toUnit.den, exact = isExactRatio)
            val numerator = multiplyCleanly(multiplyCleanly(valueArg, fromNum), toDen)
            val denominator = multiplyCleanly(fromDen, toNum)
            return divideCleanly(numerator, denominator)
        }

        private fun validateCombinatoricsBounds(name: String, n: BigInteger, r: BigInteger) {
            val maxN = BigInteger.valueOf(MAX_COMBINATORIC_N.toLong())
            if (n < BigInteger.ZERO || n > maxN || r < BigInteger.ZERO || r > n) {
                throw IllegalArgumentException(
                    "$name(n, r) requires integers with 0 <= r <= n <= $MAX_COMBINATORIC_N"
                )
            }
        }

        private fun factorial(n: Int): BigInteger {
            var acc = BigInteger.ONE
            for (i in 2..n) {
                acc = acc.multiply(BigInteger.valueOf(i.toLong()))
            }
            return acc
        }

        private fun combinations(n: Int, r: Int): BigInteger {
            val k = minOf(r, n - r)
            var acc = BigInteger.ONE
            for (i in 1..k) {
                acc = acc.multiply(BigInteger.valueOf((n - k + i).toLong()))
                    .divide(BigInteger.valueOf(i.toLong()))
            }
            return acc
        }

        private fun permutations(n: Int, r: Int): BigInteger {
            var acc = BigInteger.ONE
            for (i in 0 until r) {
                acc = acc.multiply(BigInteger.valueOf((n - i).toLong()))
            }
            return acc
        }

        private fun requireArgCount(name: String, args: List<ExprValue>, expected: Int) {
            if (args.size != expected) {
                throw IllegalArgumentException("$name expects $expected argument(s), got ${args.size}")
            }
        }

        private fun ExprValue.requireNumValue(context: String): ExprValue.Num = when (this) {
            is ExprValue.Num -> this
            is ExprValue.Formatted -> throw IllegalArgumentException(
                "Formatted value '$text' cannot be used as a number in $context"
            )
            is ExprValue.UnitLiteral -> throw IllegalArgumentException(
                "Unit literal '$unit' cannot be used as a number in $context"
            )
        }

        private fun ExprValue.requireInt(
            context: String,
            maxDigits: Int = MAX_INTEGER_OP_DIGITS
        ): BigInteger {
            val raw = requireNumValue(context).value
            if (raw.compareTo(BigDecimal.ZERO) == 0) {
                return BigInteger.ZERO
            }
            val bd = raw.stripTrailingZeros()
            if (bd.scale() > 0) {
                throw IllegalArgumentException("$context requires an integer argument, got $bd")
            }
            val totalDigits = bd.precision().toLong() - bd.scale().toLong()
            if (totalDigits > maxDigits.toLong()) {
                throw IllegalArgumentException(
                    "$context integer argument exceeds maximum digit count ($maxDigits)"
                )
            }
            return bd.toBigIntegerExact()
        }

        private fun ExprValue.requireUnit(context: String): String = when (this) {
            is ExprValue.UnitLiteral -> unit
            else -> throw IllegalArgumentException("$context expects a string unit literal (e.g. 'km')")
        }
    }
}
