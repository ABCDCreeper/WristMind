package com.wristmind.app.agent.tools

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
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
        is ExprValue.Num -> formatBigDecimal(value.value, mc)
    }

    private fun formatBigDecimal(raw: BigDecimal, mc: MathContext): String {
        if (raw.compareTo(BigDecimal.ZERO) == 0) {
            return "0"
        }
        val stripped = raw.stripTrailingZeros()
        val adjustedExponent = stripped.precision() - stripped.scale() - 1
        return if (adjustedExponent > 50 || adjustedExponent < -20) {
            stripped.round(mc).stripTrailingZeros().toString()
        } else {
            stripped.toPlainString()
        }
    }

    private sealed interface ExprValue {
        data class Num(val value: BigDecimal) : ExprValue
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
                    val a = left.requireNum("binary '$op'")
                    val b = right.requireNum("binary '$op'")
                    val res = if (op == TokenType.PLUS) a.add(b) else a.subtract(b)
                    left = ExprValue.Num(res)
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
                val a = left.requireNum("operator '${op.name.lowercase()}'")
                val b = right.requireNum("operator '${op.name.lowercase()}'")
                val res = when (op) {
                    TokenType.MUL -> a.multiply(b)
                    TokenType.DIV -> {
                        if (b.compareTo(BigDecimal.ZERO) == 0) {
                            throw ArithmeticException("Division by zero")
                        }
                        divideCleanly(a, b)
                    }
                    TokenType.MOD -> {
                        if (b.compareTo(BigDecimal.ZERO) == 0) {
                            throw ArithmeticException("Modulo by zero")
                        }
                        a.remainder(b)
                    }
                    else -> error("Unreachable")
                }
                left = ExprValue.Num(res)
            }
            return left
        }

        private fun parsePower(): ExprValue {
            enterDepth()
            try {
                val base = parseUnary()
                if (match(TokenType.POW)) {
                    val exponent = parsePower()
                    val a = base.requireNum("exponentiation")
                    val b = exponent.requireNum("exponentiation")
                    return ExprValue.Num(computePower(a, b))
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
                        ExprValue.Num(parseUnary().requireNum("unary '+'"))
                    }
                    TokenType.MINUS -> {
                        advance()
                        ExprValue.Num(parseUnary().requireNum("unary '-'").negate())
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
                    ExprValue.Num(bd)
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
                        ExprValue.Num(constant)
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

        private fun divideCleanly(a: BigDecimal, b: BigDecimal): BigDecimal =
            try {
                a.divide(b)
            } catch (_: ArithmeticException) {
                a.divide(b, mc)
            }

        private fun computePower(base: BigDecimal, exponent: BigDecimal): BigDecimal {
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
                    return BigDecimal.ONE
                }
                if (expInt > 0) {
                    return if (base.precision().toLong() * expInt <= MAX_EXACT_POWER_DIGITS) {
                        base.pow(expInt)
                    } else {
                        base.pow(expInt, mc)
                    }
                }
                // expInt < 0
                if (base.compareTo(BigDecimal.ZERO) == 0) {
                    throw ArithmeticException("Zero cannot be raised to a negative power")
                }
                val posExp = -expInt
                val denom = if (base.precision().toLong() * posExp <= MAX_EXACT_POWER_DIGITS) {
                    base.pow(posExp)
                } else {
                    base.pow(posExp, mc)
                }
                return divideCleanly(BigDecimal.ONE, denom)
            }
            val res = base.toDouble().pow(exponent.toDouble())
            return doubleToBigDecimal(res, "pow")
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
                    val x = args[0].requireNum("log").toDouble()
                    val base = args[1].requireNum("log").toDouble()
                    require(x > 0.0 && base > 0.0 && base != 1.0) {
                        "log(x, base) requires x > 0, base > 0, base != 1"
                    }
                    ExprValue.Num(doubleToBigDecimal(ln(x) / ln(base), name))
                }
                else -> throw IllegalArgumentException("log expects 1 or 2 arguments, got ${args.size}")
            }
            "abs" -> unaryBigDecimal(name, args) { it.abs() }
            "floor" -> unaryBigDecimal(name, args) { it.setScale(0, java.math.RoundingMode.FLOOR) }
            "ceil" -> unaryBigDecimal(name, args) { it.setScale(0, java.math.RoundingMode.CEILING) }
            "round" -> unaryBigDecimal(name, args) { it.setScale(0, java.math.RoundingMode.HALF_UP) }
            "sign" -> unaryBigDecimal(name, args) { BigDecimal(it.signum()) }

            // 2-arg / variadic numeric
            "atan2" -> {
                requireArgCount(name, args, 2)
                val y = args[0].requireNum(name).toDouble()
                val x = args[1].requireNum(name).toDouble()
                ExprValue.Num(doubleToBigDecimal(atan2(y, x), name))
            }
            "pow" -> {
                requireArgCount(name, args, 2)
                ExprValue.Num(computePower(args[0].requireNum(name), args[1].requireNum(name)))
            }
            "min" -> {
                require(args.isNotEmpty()) { "min expects at least 1 argument" }
                val nums = args.map { it.requireNum(name) }
                ExprValue.Num(nums.reduce { acc, v -> acc.min(v) })
            }
            "max" -> {
                require(args.isNotEmpty()) { "max expects at least 1 argument" }
                val nums = args.map { it.requireNum(name) }
                ExprValue.Num(nums.reduce { acc, v -> acc.max(v) })
            }

            // Combinatorics & integer ops
            "fact" -> {
                requireArgCount(name, args, 1)
                val n = args[0].requireInt(name)
                if (n < BigInteger.ZERO || n > BigInteger.valueOf(MAX_FACTORIAL.toLong())) {
                    throw IllegalArgumentException("fact(n) requires an integer 0 <= n <= $MAX_FACTORIAL")
                }
                ExprValue.Num(BigDecimal(factorial(n.toInt())))
            }
            "ncr" -> {
                requireArgCount(name, args, 2)
                val n = args[0].requireInt(name)
                val r = args[1].requireInt(name)
                validateCombinatoricsBounds(name, n, r)
                ExprValue.Num(BigDecimal(combinations(n.toInt(), r.toInt())))
            }
            "npr" -> {
                requireArgCount(name, args, 2)
                val n = args[0].requireInt(name)
                val r = args[1].requireInt(name)
                validateCombinatoricsBounds(name, n, r)
                ExprValue.Num(BigDecimal(permutations(n.toInt(), r.toInt())))
            }
            "gcd" -> {
                requireArgCount(name, args, 2)
                val a = args[0].requireInt(name)
                val b = args[1].requireInt(name)
                ExprValue.Num(BigDecimal(a.gcd(b)))
            }
            "lcm" -> {
                requireArgCount(name, args, 2)
                val a = args[0].requireInt(name).abs()
                val b = args[1].requireInt(name).abs()
                val result = if (a == BigInteger.ZERO || b == BigInteger.ZERO) {
                    BigInteger.ZERO
                } else {
                    a.divide(a.gcd(b)).multiply(b)
                }
                ExprValue.Num(BigDecimal(result))
            }

            // Base conversions
            "tohex" -> formatRadix(name, args, 16, "0x", uppercase = true)
            "tobin" -> formatRadix(name, args, 2, "0b", uppercase = false)
            "tooct" -> formatRadix(name, args, 8, "0o", uppercase = false)

            // Unit conversion
            "convert" -> {
                requireArgCount(name, args, 3)
                val value = args[0].requireNum(name)
                val fromUnit = args[1].requireUnit(name)
                val toUnit = args[2].requireUnit(name)
                ExprValue.Num(convertUnits(value, fromUnit, toUnit))
            }

            else -> throw IllegalArgumentException("Unknown function '$name'")
        }

        private inline fun unaryDouble(
            name: String,
            args: List<ExprValue>,
            fn: (Double) -> Double
        ): ExprValue {
            requireArgCount(name, args, 1)
            val x = args[0].requireNum(name).toDouble()
            return ExprValue.Num(doubleToBigDecimal(fn(x), name))
        }

        private inline fun unaryBigDecimal(
            name: String,
            args: List<ExprValue>,
            fn: (BigDecimal) -> BigDecimal
        ): ExprValue {
            requireArgCount(name, args, 1)
            return ExprValue.Num(fn(args[0].requireNum(name)))
        }

        private fun formatRadix(
            name: String,
            args: List<ExprValue>,
            radix: Int,
            prefix: String,
            uppercase: Boolean
        ): ExprValue {
            requireArgCount(name, args, 1)
            val n = args[0].requireInt(name)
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

        private fun convertUnits(value: BigDecimal, rawFrom: String, rawTo: String): BigDecimal {
            val from = rawFrom.trim().lowercase()
            val to = rawTo.trim().lowercase()

            if (from in TEMPERATURE_UNITS || to in TEMPERATURE_UNITS) {
                if (from !in TEMPERATURE_UNITS || to !in TEMPERATURE_UNITS) {
                    throw IllegalArgumentException("Incompatible unit categories: '$from' cannot be converted to '$to'")
                }
                if (from == to) return value
                val celsius = when (from) {
                    "c" -> value
                    "f" -> divideCleanly(value.subtract(BigDecimal(32)).multiply(BigDecimal(5)), BigDecimal(9))
                    "k" -> value.subtract(BigDecimal("273.15"))
                    else -> error("Unreachable")
                }
                return when (to) {
                    "c" -> celsius
                    "f" -> divideCleanly(celsius.multiply(BigDecimal(9)), BigDecimal(5)).add(BigDecimal(32))
                    "k" -> celsius.add(BigDecimal("273.15"))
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
            if (from == to) return value
            val numerator = value.multiply(fromUnit.num).multiply(toUnit.den)
            val denominator = fromUnit.den.multiply(toUnit.num)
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

        private fun ExprValue.requireNum(context: String): BigDecimal = when (this) {
            is ExprValue.Num -> value
            is ExprValue.Formatted -> throw IllegalArgumentException(
                "Formatted value '$text' cannot be used as a number in $context"
            )
            is ExprValue.UnitLiteral -> throw IllegalArgumentException(
                "Unit literal '$unit' cannot be used as a number in $context"
            )
        }

        private fun ExprValue.requireInt(context: String): BigInteger {
            val bd = requireNum(context).stripTrailingZeros()
            if (bd.scale() > 0) {
                throw IllegalArgumentException("$context requires an integer argument, got $bd")
            }
            return bd.toBigIntegerExact()
        }

        private fun ExprValue.requireUnit(context: String): String = when (this) {
            is ExprValue.UnitLiteral -> unit
            else -> throw IllegalArgumentException("$context expects a string unit literal (e.g. 'km')")
        }
    }
}
