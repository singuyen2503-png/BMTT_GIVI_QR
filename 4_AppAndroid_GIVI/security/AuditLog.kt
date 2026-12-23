package com.example.givixi.security

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest
import java.security.PublicKey

data class AuditEntry(
    val seq: Long, val at: Long, val action: String, val detail: String,
    val prev: String, val hash: String, val sig: String
) {

    val code get() = "$seq-${hash.take(12)}"
}

data class AuditCheck(val total: Int, val brokenAt: Long?)

object AuditChain {
    val GENESIS = "0".repeat(64)

    fun append(prev: AuditEntry?, at: Long, action: String, detail: String, signer: TicketSigner): AuditEntry {
        val seq = (prev?.seq ?: 0) + 1
        val prevHash = prev?.hash ?: GENESIS
        val hash = hash(seq, at, action, detail, prevHash)
        return AuditEntry(seq, at, action, detail, prevHash, hash, QrCodec.b64e(signer.sign(message(hash))))
    }

    fun check(entries: List<AuditEntry>, key: PublicKey): AuditCheck {
        var prev = GENESIS
        entries.forEachIndexed { i, e ->
            val ok = e.seq == i + 1L && e.prev == prev && e.hash == hash(e.seq, e.at, e.action, e.detail, e.prev) &&
                try { Ecdsa.verify(key, QrCodec.b64d(e.sig), message(e.hash)) } catch (_: Exception) { false }
            if (!ok) return AuditCheck(entries.size, i + 1L)
            prev = e.hash
        }
        return AuditCheck(entries.size, null)
    }

    private fun message(hash: String) = "GIVI-AUDIT|$hash".toByteArray(Charsets.US_ASCII)

    private fun hash(seq: Long, at: Long, action: String, detail: String, prev: String): String {
        val text = QrCodec.canonicalJson(mapOf("seq" to seq, "at" to at, "action" to action, "detail" to detail, "prev" to prev))
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}

class AuditLog(context: Context, private val signer: TicketSigner, dbName: String = "givixi_audit.db") :
    SQLiteOpenHelper(context, dbName, null, 1) {

    override fun onCreate(db: SQLiteDatabase) = db.execSQL(
        "CREATE TABLE audit (seq INTEGER PRIMARY KEY, at INTEGER NOT NULL, action TEXT NOT NULL, detail TEXT NOT NULL, " +
            "prev TEXT NOT NULL, hash TEXT NOT NULL, sig TEXT NOT NULL)")

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized
    fun add(action: String, detail: String, at: Long = System.currentTimeMillis() / 1000): AuditEntry {
        val e = AuditChain.append(read("ORDER BY seq DESC LIMIT 1").firstOrNull(), at, action, detail, signer)
        writableDatabase.insertOrThrow("audit", null, ContentValues().apply {
            put("seq", e.seq); put("at", e.at); put("action", e.action); put("detail", e.detail)
            put("prev", e.prev); put("hash", e.hash); put("sig", e.sig)
        })
        return e
    }

    fun all() = read("ORDER BY seq")
    fun recent(limit: Int = 8) = read("ORDER BY seq DESC LIMIT $limit")
    fun check() = AuditChain.check(all(), Ecdsa.publicFromDer(signer.publicKeyDer))

    private fun read(tail: String): List<AuditEntry> =
        readableDatabase.rawQuery("SELECT seq, at, action, detail, prev, hash, sig FROM audit $tail", null).use { c ->
            buildList {
                while (c.moveToNext()) add(AuditEntry(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3),
                    c.getString(4), c.getString(5), c.getString(6)))
            }
        }
}
