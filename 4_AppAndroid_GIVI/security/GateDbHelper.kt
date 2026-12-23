package com.example.givixi.security

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import java.security.PublicKey

data class GateLogEntry(
    val at: Long, val gate: String, val code: String, val kind: String,
    val vehicle: String, val plate: String, val ticketCode: String
)

class GateDbHelper(
    context: Context,
    dbName: String = "givixi_gate.db",
    private val locallyRevoked: (String) -> Boolean
) : SQLiteOpenHelper(context, dbName, null, 2), GateStore {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE trusted_keys (kid TEXT PRIMARY KEY, der TEXT NOT NULL, label TEXT, added_at INTEGER)")
        db.execSQL(CREATE_CRL)
        db.execSQL("CREATE TABLE used (tid TEXT PRIMARY KEY, at INTEGER)")
        db.execSQL("CREATE TABLE used_slot (tid TEXT, slot INTEGER, PRIMARY KEY (tid, slot))")
        db.execSQL("CREATE TABLE pass_state (tid TEXT PRIMARY KEY, inside INTEGER, at INTEGER)")
        db.execSQL("CREATE TABLE gate_log (at INTEGER, gate TEXT, code TEXT, kind TEXT, vehicle TEXT, plate TEXT, ticket_code TEXT, tid TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE crl RENAME TO crl_v1")
            db.execSQL(CREATE_CRL)
            db.execSQL("INSERT INTO crl (kid, ver, iat, revoked) SELECT kid, ver, iat, revoked FROM crl_v1")
            db.execSQL("DROP TABLE crl_v1")
        }
    }

    fun addTrustedKey(der: ByteArray, label: String): String {
        Ecdsa.publicFromDer(der)
        val kid = QrCodec.keyId(der)
        writableDatabase.insertWithOnConflict("trusted_keys", null, ContentValues().apply {
            put("kid", kid); put("der", QrCodec.b64e(der)); put("label", label)
            put("added_at", System.currentTimeMillis() / 1000)
        }, SQLiteDatabase.CONFLICT_IGNORE)
        return kid
    }

    fun trustedKeys(): Map<String, PublicKey> {
        val out = LinkedHashMap<String, PublicKey>()
        readableDatabase.rawQuery("SELECT kid, der FROM trusted_keys", null).use { c ->
            while (c.moveToNext()) runCatching { out[c.getString(0)] = Ecdsa.publicFromDer(QrCodec.b64d(c.getString(1))) }
        }
        return out
    }

    fun trustedKeyLabels(): List<Pair<String, String>> =
        readableDatabase.rawQuery("SELECT kid, label FROM trusted_keys ORDER BY added_at", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0) to (c.getString(1) ?: "")) }
        }

    fun removeTrustedKey(kid: String): Boolean =
        writableDatabase.delete("trusted_keys", "kid = ?", arrayOf(kid)) > 0

    fun crlVersion(kid: String): Long =
        readableDatabase.rawQuery("SELECT ver FROM crl WHERE kid = ?", arrayOf(kid)).use {
            if (it.moveToFirst()) it.getLong(0) else -1L
        }

    fun crlVersions(): Map<String, Long> =
        readableDatabase.rawQuery("SELECT kid, ver FROM crl", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getLong(1)) }
        }

    fun saveCrlIfNewer(crl: Crl): Boolean {
        if (crl.version <= crlVersion(crl.kid)) return false
        writableDatabase.insertWithOnConflict("crl", null, ContentValues().apply {
            put("kid", crl.kid); put("ver", crl.version); put("iat", crl.issuedAt)
            put("revoked", crl.revoked.joinToString(","))
        }, SQLiteDatabase.CONFLICT_REPLACE)
        cachedCrl = null
        return true
    }

    @Volatile private var cachedCrl: Map<String, Set<String>>? = null
    private fun crlSets(): Map<String, Set<String>> = cachedCrl ?: readableDatabase
        .rawQuery("SELECT kid, revoked FROM crl", null).use { c ->
            buildMap {
                while (c.moveToNext()) put(c.getString(0), c.getString(1).split(',').filter { s -> s.isNotEmpty() }.toSet())
            }
        }.also { cachedCrl = it }

    override fun isRevoked(kid: String, tid: String) = crlSets()[kid]?.contains(tid) == true || locallyRevoked(tid)

    override fun usedAt(tid: String): Long? =
        readableDatabase.rawQuery("SELECT at FROM used WHERE tid = ?", arrayOf(tid)).use { if (it.moveToFirst()) it.getLong(0) else null }

    override fun slotUsed(tid: String, slot: Long) =
        readableDatabase.rawQuery("SELECT 1 FROM used_slot WHERE tid = ? AND slot = ?", arrayOf(tid, slot.toString())).use { it.moveToFirst() }

    override fun isInside(tid: String) =
        readableDatabase.rawQuery("SELECT inside FROM pass_state WHERE tid = ?", arrayOf(tid)).use { it.moveToFirst() && it.getInt(0) == 1 }

    override fun commit(gate: Gate, payload: JSONObject, slot: Long?, nowSec: Long) {
        val db = writableDatabase
        val tid = payload.getString("tid")
        db.beginTransaction()
        try {
            if (slot == null) {
                db.insertOrThrow("used", null, ContentValues().apply { put("tid", tid); put("at", nowSec) })
            } else {
                db.insertOrThrow("used_slot", null, ContentValues().apply { put("tid", tid); put("slot", slot) })
                db.insertWithOnConflict("pass_state", null, ContentValues().apply {
                    put("tid", tid); put("inside", if (gate == Gate.ENTRY) 1 else 0); put("at", nowSec)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            log(db, nowSec, gate, VerifyCode.OK, payload)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun logRejected(gate: Gate, code: VerifyCode, payload: JSONObject?) =
        log(writableDatabase, System.currentTimeMillis() / 1000, gate, code, payload)

    private fun log(db: SQLiteDatabase, at: Long, gate: Gate, code: VerifyCode, p: JSONObject?) {
        db.insert("gate_log", null, ContentValues().apply {
            put("at", at); put("gate", gate.name); put("code", code.name)
            put("kind", p?.optString("k") ?: ""); put("vehicle", p?.optString("vt") ?: "")
            put("plate", p?.optString("bs") ?: ""); put("ticket_code", p?.optString("ma")?.ifEmpty { p.optString("nm") } ?: "")
            put("tid", p?.optString("tid") ?: "")
        })
    }

    fun recentLog(limit: Int = 30): List<GateLogEntry> =
        readableDatabase.rawQuery(
            "SELECT at, gate, code, kind, vehicle, plate, ticket_code FROM gate_log ORDER BY rowid DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(GateLogEntry(c.getLong(0), c.getString(1), c.getString(2), c.getString(3) ?: "",
                    c.getString(4) ?: "", c.getString(5) ?: "", c.getString(6) ?: ""))
            }
        }

    fun attendance(from: Long): List<Attendance> = readableDatabase.rawQuery(
        "SELECT ticket_code, plate, MIN(at), COUNT(*) FROM gate_log WHERE kind = 'T' AND gate = 'ENTRY' AND code = 'OK' " +
            "AND at >= CAST(? AS INTEGER) GROUP BY tid ORDER BY MIN(at)", arrayOf(from.toString())
    ).use { c -> buildList { while (c.moveToNext()) add(Attendance(c.getString(0), c.getString(1), c.getLong(2), c.getInt(3))) } }

    private companion object {
        const val CREATE_CRL = "CREATE TABLE crl (kid TEXT PRIMARY KEY, ver INTEGER, iat INTEGER, revoked TEXT)"
    }
}

data class Attendance(val holder: String, val plate: String, val firstIn: Long, val entries: Int)
