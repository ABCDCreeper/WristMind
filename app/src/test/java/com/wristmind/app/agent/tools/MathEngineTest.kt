package com.wristmind.app.agent.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MathEngineTest {

    @Test
    fun exactBigDecimalArithmetic() {
        assertEquals("0.3", MathEngine.evaluate("0.1 + 0.2").getOrThrow())
        assertEquals(
            "24691357802469135781",
            MathEngine.evaluate("(12345678901234567890 * 2) + 1").getOrThrow()
        )
        assertEquals("1036", MathEngine.evaluate("2^10 + 3*4").getOrThrow())
        assertEquals("1", MathEngine.evaluate("10 % 3").getOrThrow())
    }

    @Test
    fun scientificFunctionsAndConstants() {
        val sinVal = MathEngine.evaluate("sin(rad(30))").getOrThrow()
        assertEquals(0.5, sinVal.toDouble(), 1e-9)

        assertEquals(
            "16",
            MathEngine.evaluate("sqrt(144) + log10(1000) + ln(e)").getOrThrow()
        )
        assertEquals("180", MathEngine.evaluate("deg(pi)").getOrThrow())
    }

    @Test
    fun combinatoricsAndIntegerOps() {
        assertEquals("3628800", MathEngine.evaluate("fact(10)").getOrThrow())
        assertEquals("120", MathEngine.evaluate("nCr(10, 3)").getOrThrow())
        assertEquals("20", MathEngine.evaluate("nPr(5, 2)").getOrThrow())
        assertEquals("6", MathEngine.evaluate("gcd(48, 18)").getOrThrow())
        assertEquals("36", MathEngine.evaluate("lcm(12, 18)").getOrThrow())
    }

    @Test
    fun baseAndUnitConversions() {
        assertEquals("0xFF", MathEngine.evaluate("toHex(255)").getOrThrow())
        assertEquals("0b1010", MathEngine.evaluate("toBin(10)").getOrThrow())
        assertEquals("212", MathEngine.evaluate("convert(100, 'c', 'f')").getOrThrow())
        assertEquals("0", MathEngine.evaluate("convert(273.15, \"k\", \"c\")").getOrThrow())
        assertEquals("1500", MathEngine.evaluate("convert(1.5, 'km', 'm')").getOrThrow())
        assertEquals("1024", MathEngine.evaluate("convert(1, 'gb', 'mb')").getOrThrow())
        assertEquals("1000", MathEngine.evaluate("convert(1, 'kg', 'g')").getOrThrow())
        assertEquals("16", MathEngine.evaluate("convert(1, 'lb', 'oz')").getOrThrow())
        assertEquals("3600", MathEngine.evaluate("convert(1, 'h', 's')").getOrThrow())
        assertEquals("10", MathEngine.evaluate("convert(36, 'km/h', 'm/s')").getOrThrow())
        assertEquals("1", MathEngine.evaluate("convert(10000, 'm2', 'ha')").getOrThrow())
        assertEquals("180", MathEngine.evaluate("convert(pi, 'rad', 'deg')").getOrThrow())
    }

    @Test
    fun pathologicalAndErrorCases() {
        assertTrue(MathEngine.evaluate("1 / 0").isFailure)
        assertTrue(MathEngine.evaluate("10 % 0").isFailure)
        assertTrue(MathEngine.evaluate("fact(100000)").isFailure)
        assertTrue(MathEngine.evaluate("fact(-1)").isFailure)
        assertTrue(MathEngine.evaluate("2^999999999").isFailure)
        assertTrue(MathEngine.evaluate("convert(1, 'km', 'kg')").isFailure)
        assertTrue(MathEngine.evaluate("convert(1, 'unknown', 'm')").isFailure)

        val deeplyNested = "(".repeat(300) + "1" + ")".repeat(300)
        assertTrue(MathEngine.evaluate(deeplyNested).isFailure)

        val malformed = MathEngine.evaluate("2 + * 3")
        assertTrue(malformed.isFailure)
        assertFalse(malformed.exceptionOrNull()?.message.isNullOrBlank())

        val blank = MathEngine.evaluate("   ")
        assertTrue(blank.isFailure)
        assertFalse(blank.exceptionOrNull()?.message.isNullOrBlank())
    }

    @Test
    fun scientificNotationPathologicalAndPrecisionRounding() {
        // Bounded integer / scale guards on extreme scientific-notation literals
        assertTrue(MathEngine.evaluate("fact(1e999999999)").isFailure)
        assertTrue(MathEngine.evaluate("toHex(1e999999999)").isFailure)
        assertTrue(MathEngine.evaluate("1e999999999 % 3").isFailure)
        assertTrue(MathEngine.evaluate("gcd(1e999999999, 2)").isFailure)
        assertTrue(MathEngine.evaluate("lcm(1e999999999, 2)").isFailure)

        assertEquals("1E+999999999", MathEngine.evaluate("1e999999999 + 1").getOrThrow())
        assertEquals("1E+999999999", MathEngine.evaluate("floor(1e999999999)").getOrThrow())
        assertEquals("0", MathEngine.evaluate("floor(1e-999999999)").getOrThrow())

        // Long exponent arithmetic avoids 32-bit Int overflow
        assertEquals("1E+2000000000", MathEngine.evaluate("1e2000000000").getOrThrow())
        assertEquals("9.9E+2147483648", MathEngine.evaluate("99e2147483647").getOrThrow())

        // Precision rounding applies to constants & irrational conversions without breaking exactness
        assertEquals("3.14159265359", MathEngine.evaluate("pi").getOrThrow())
        assertEquals("3.14159", MathEngine.evaluate("pi", precision = 6).getOrThrow())
        assertEquals("3.14159265359", MathEngine.evaluate("convert(180, 'deg', 'rad')").getOrThrow())
        assertEquals("180", MathEngine.evaluate("convert(pi, 'rad', 'deg')").getOrThrow())
    }
}
