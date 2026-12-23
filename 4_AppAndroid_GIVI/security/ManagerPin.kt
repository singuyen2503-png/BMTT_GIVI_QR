package com.example.givixi.security

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

interface PinStore {
    var record: String?
    var fails: Int
    var lockedUntil: Long
}

sealed class PinResult {
    object Ok : PinResult()
    data class Wrong(val triesLeft: Int) : PinResult()
    data class Locked(val seconds: Long) : PinResult()
}

class ManagerPin(
    private val store: PinStore,
    private val nowSec: () -> Long = { System.currentTimeMillis() / 1000 }
) {
    val isSet: Boolean get() = store.record != null

    fun create(pin: String): Boolean {
        if (isSet || !isValid(pin)) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        store.record = QrCodec.b64e(salt) + "." + QrCodec.b64e(hash(pin, salt))
        store.fails = 0
        store.lockedUntil = 0
        return true
    }

    fun check(pin: String): PinResult {
        val wait = store.lockedUntil - nowSec()
        if (wait > 0) return PinResult.Locked(wait)
        val (salt, expected) = (store.record ?: return PinResult.Wrong(0)).split('.').map { QrCodec.b64d(it) }
        if (MessageDigest.isEqual(hash(pin, salt), expected)) {
            store.fails = 0
            return PinResult.Ok
        }
        val fails = store.fails + 1
        if (fails >= MAX_TRIES) {
            store.fails = 0
            store.lockedUntil = nowSec() + LOCK_SECONDS
            return PinResult.Locked(LOCK_SECONDS)
        }
        store.fails = fails
        return PinResult.Wrong(MAX_TRIES - fails)
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 50_000, 160)).encoded

    companion object {
        const val LENGTH = 6
        const val MAX_TRIES = 5
        const val LOCK_SECONDS = 300L
        fun isValid(pin: String) = pin.length == LENGTH && pin.all { it in '0'..'9' }
    }
}

class PrefsPinStore(context: Context) : PinStore {
    private val prefs = context.getSharedPreferences("givixi_manager_pin", Context.MODE_PRIVATE)
    override var record: String?
        get() = prefs.getString("record", null)
        set(v) { prefs.edit().putString("record", v).commit() }
    override var fails: Int
        get() = prefs.getInt("fails", 0)
        set(v) { prefs.edit().putInt("fails", v).commit() }
    override var lockedUntil: Long
        get() = prefs.getLong("locked_until", 0)
        set(v) { prefs.edit().putLong("locked_until", v).commit() }
}
