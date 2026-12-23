package com.example.givixi.security

import org.junit.Assert.assertEquals
import org.junit.Test

class SecurityDemoTest {
    @Test
    fun everyAttackGetsTheExpectedCode() {
        val r = SecurityDemo.run(SoftwareSigner())
        assertEquals(11, r.size)
        r.forEach { assertEquals(it.name, it.expected, it.actual) }
    }
}
