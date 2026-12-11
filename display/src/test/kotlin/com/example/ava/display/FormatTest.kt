package com.example.ava.display

import org.junit.Test
import kotlin.test.assertEquals

class FormatTest {
    @Test
    fun `g writes floats as printf percent g`() {
        assertEquals("1", Format.g(1f))
        assertEquals("0", Format.g(0f))
        assertEquals("57", Format.g(57f))
        assertEquals("100", Format.g(100f))
        assertEquals("21.5", Format.g(21.5f))
        assertEquals("20.1", Format.g(20.1f))
        assertEquals("-3.5", Format.g(-3.5f))
        assertEquals("0.0001", Format.g(0.0001f))
        assertEquals("1e-05", Format.g(0.00001f))
        assertEquals("123457", Format.g(123456.7f))
        assertEquals("1.23457e+06", Format.g(1234567f))
        assertEquals("1e+06", Format.g(999999.9f))
    }

    @Test
    fun `fixed rounds the exact binary value and keeps the sign of zero`() {
        // 21.45f is 21.4500007..., so up
        assertEquals("21.5", Format.fixed(21.45f, 1))
        // 0.125 is exact: a tie goes to even
        assertEquals("0.12", Format.fixed(0.125f, 2))
        assertEquals("2", Format.fixed(2.5f, 0))
        assertEquals("-0.0", Format.fixed(-0.04f, 1))
        assertEquals("1234.000", Format.fixed(1234f, 3))
        assertEquals("21.5 °C", Format.withUnit(21.5f, 1, "°C"))
        assertEquals("7", Format.withUnit(7f, 0, ""))
    }

    @Test
    fun `cut counts characters not chars`() {
        assertEquals("Größe", Format.cut("Größenordnung", 5))
        assertEquals("Привет", Format.cut("Привет мир", 6))
        assertEquals("a😀", Format.cut("a😀b", 2))
        assertEquals("kurz", Format.cut("kurz", 24))
    }
}
