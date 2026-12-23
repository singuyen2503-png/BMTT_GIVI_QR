package com.example.givixi.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagerPinTest {
    private class MemoryPinStore : PinStore {
        override var record: String? = null
        override var fails = 0
        override var lockedUntil = 0L
    }

    private var now = 1_000L
    private val store = MemoryPinStore()
    private val pin = ManagerPin(store) { now }

    @Test
    fun createsOnceAndNeverStoresPlainPin() {
        assertFalse(pin.create("12345"))
        assertFalse(pin.create("12345a"))
        assertTrue(pin.create("135790"))
        assertFalse("không được ghi đè PIN đã có", pin.create("000000"))
        assertFalse(store.record!!.contains("135790"))
        assertEquals(PinResult.Ok, pin.check("135790"))
        assertEquals(PinResult.Wrong(4), pin.check("000000"))
    }

    @Test
    fun locksAfterFiveWrongTries() {
        pin.create("135790")
        repeat(4) { assertEquals(PinResult.Wrong(4 - it), pin.check("111111")) }
        assertEquals(PinResult.Locked(300), pin.check("111111"))
        now += 299
        assertEquals("đang khoá thì PIN đúng cũng không được", PinResult.Locked(1), pin.check("135790"))
        now += 1
        assertEquals(PinResult.Ok, pin.check("135790"))
    }

    @Test
    fun correctPinResetsCounter() {
        pin.create("135790")
        repeat(4) { pin.check("111111") }
        assertEquals(PinResult.Ok, pin.check("135790"))
        assertEquals(PinResult.Wrong(4), pin.check("111111"))
    }

    @Test
    fun withoutPinNothingIsAccepted() = assertEquals(PinResult.Wrong(0), pin.check("000000"))
}
