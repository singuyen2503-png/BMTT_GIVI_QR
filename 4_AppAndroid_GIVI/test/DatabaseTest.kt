package com.example.givixi

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.givixi.data.TicketDbHelper
import com.example.givixi.security.AuditLog
import com.example.givixi.security.Crl
import com.example.givixi.security.Ecdsa
import com.example.givixi.security.Gate
import com.example.givixi.security.GateDbHelper
import com.example.givixi.security.KeystoreSigner
import com.example.givixi.security.QrCodec
import com.example.givixi.security.SoftwareSigner
import com.example.givixi.security.TicketQr
import com.example.givixi.security.TicketVerifier
import com.example.givixi.security.VerifyCode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val tickets = "test_parking.db"
    private val gate = "test_gate.db"
    private val audit = "test_audit.db"

    @Before @After
    fun clean() { ctx.deleteDatabase(tickets); ctx.deleteDatabase(gate); ctx.deleteDatabase(audit) }

    private fun openGate() = GateDbHelper(ctx, gate) { false }

    @Test
    fun ticketDbUpgradesFromV3KeepingData() {

        ctx.openOrCreateDatabase(tickets, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("""CREATE TABLE tickets (id INTEGER PRIMARY KEY AUTOINCREMENT, ticket_code TEXT NOT NULL,
                vehicle_type TEXT NOT NULL, plate_last3 TEXT, price INTEGER NOT NULL, timestamp INTEGER NOT NULL,
                date_string TEXT NOT NULL, daily_sequence INTEGER NOT NULL, shift_session INTEGER DEFAULT 1,
                is_cancelled INTEGER DEFAULT 0)""")
            db.execSQL("""CREATE TABLE shift_sessions (id INTEGER PRIMARY KEY AUTOINCREMENT, date_string TEXT NOT NULL,
                session_number INTEGER NOT NULL, electric_count INTEGER NOT NULL, motorbike_count INTEGER NOT NULL,
                total_tickets INTEGER NOT NULL, total_money INTEGER NOT NULL, timestamp INTEGER NOT NULL)""")
            db.execSQL("INSERT INTO tickets VALUES (1,'XM-101126-001','MOTORBIKE','123',3000,1,'10/11/2026',1,1,0)")
            db.version = 3
        }
        TicketDbHelper(ctx, tickets).use { h ->
            h.writableDatabase.rawQuery("SELECT ticket_code, plate_last3, price, qr_tid, qr_token FROM tickets", null).use { c ->
                assertEquals(1, c.count)
                c.moveToFirst()
                assertEquals("XM-101126-001", c.getString(0))
                assertEquals("123", c.getString(1))
                assertEquals(3000, c.getInt(2))
                assertTrue(c.isNull(3) && c.isNull(4))
            }
            assertEquals(4, h.writableDatabase.version)
            assertFalse(h.isQrTidCancelled("khong-co"))
        }
    }

    @Test
    fun gateDbUpgradesFromV1KeepingCrl() {
        ctx.openOrCreateDatabase(gate, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("CREATE TABLE trusted_keys (kid TEXT PRIMARY KEY, der TEXT NOT NULL, label TEXT, added_at INTEGER)")
            db.execSQL("CREATE TABLE crl (id INTEGER PRIMARY KEY CHECK (id = 1), kid TEXT, ver INTEGER, iat INTEGER, revoked TEXT)")
            db.execSQL("INSERT INTO crl VALUES (1,'aa',7,1,'t1,t2')")
            db.version = 1
        }
        openGate().use { g ->
            assertEquals(7L, g.crlVersion("aa"))
            assertTrue(g.isRevoked("aa", "t2"))
        }
    }

    @Test
    fun crlIsSeparatePerIssuer() = openGate().use { g ->
        assertTrue(g.saveCrlIfNewer(Crl("aa", 50, 1, listOf("t1"))))
        assertTrue("CRL v1 của nơi khác không bị v50 chặn", g.saveCrlIfNewer(Crl("bb", 1, 1, listOf("t2"))))
        assertTrue(g.isRevoked("aa", "t1") && g.isRevoked("bb", "t2"))
        assertFalse("nơi này không thu hồi được vé của nơi khác", g.isRevoked("aa", "t2"))
        assertFalse("CRL cũ bị từ chối", g.saveCrlIfNewer(Crl("aa", 49, 1, emptyList())))
        assertTrue(g.isRevoked("aa", "t1"))
    }

    @Test
    fun usedTicketStaysUsedAfterRestart() {
        val signer = KeystoreSigner("givixi_test_signer")
        val now = System.currentTimeMillis() / 1000
        val qr = TicketQr.sign(TicketQr.luotPayload(TicketQr.newTid(), signer.kid, "XM-1", "XM", "123", 3000, now), signer)
        fun scan() = openGate().use { g ->
            g.addTrustedKey(signer.publicKeyDer, "test")
            TicketVerifier(g.trustedKeys(), g).verify(qr, Gate.EXIT, now).code
        }
        assertEquals(VerifyCode.OK, scan())
        assertEquals(VerifyCode.REPLAY, scan())
    }

    @Test
    fun ticketIsUsedOnlyAfterConfirm() = openGate().use { g ->
        val s = SoftwareSigner()
        val now = System.currentTimeMillis() / 1000
        g.addTrustedKey(s.publicKeyDer, "test")
        val qr = TicketQr.sign(TicketQr.luotPayload(TicketQr.newTid(), s.kid, "XM-1", "XM", "123", 3000, now), s)
        fun verify(commit: Boolean) = TicketVerifier(g.trustedKeys(), g).verify(qr, Gate.EXIT, now, commit).code
        assertEquals(VerifyCode.OK, verify(false))
        assertEquals(VerifyCode.OK, verify(false))
        assertEquals(0, g.recentLog().size)
        assertEquals(VerifyCode.OK, verify(true))
        assertEquals(VerifyCode.REPLAY, verify(true))
        assertEquals(VerifyCode.REPLAY, verify(false))
    }

    @Test
    fun auditLogDetectsDirectDatabaseEdit() {
        val signer = KeystoreSigner("givixi_test_signer")
        AuditLog(ctx, signer, audit).use { a ->
            repeat(5) { a.add("Bán vé", "vé $it, 3000đ") }
            assertEquals(null, a.check().brokenAt)
        }
        ctx.openOrCreateDatabase(audit, Context.MODE_PRIVATE, null).use { it.execSQL("UPDATE audit SET detail = 'vé 2, 0đ' WHERE seq = 3") }
        AuditLog(ctx, signer, audit).use { assertEquals(3L, it.check().brokenAt) }
    }

    @Test
    fun attendanceWithDynamicQr() = openGate().use { g ->
        val issuer = SoftwareSigner()
        val phone = SoftwareSigner()
        val now = System.currentTimeMillis() / 1000
        g.addTrustedKey(issuer.publicKeyDer, "test")
        val tid = TicketQr.newTid()
        val point = Ecdsa.rawPoint(Ecdsa.publicFromDer(phone.publicKeyDer))
        val token = TicketQr.sign(mapOf("v" to 1, "tid" to tid, "kid" to issuer.kid, "k" to "T", "vt" to "XM", "bs" to "29B1-246.80",
            "nm" to "Nguyễn Văn A", "iat" to now, "nbf" to now, "exp" to now + 86400, "hpk" to QrCodec.b64e(point)), issuer)
        fun scan(qr: String, gate: Gate, at: Long) = TicketVerifier(g.trustedKeys(), g).verify(qr, gate, at).code
        val first = TicketQr.dynamicQr(token, tid, phone, now)
        assertEquals(VerifyCode.DYNAMIC_REQUIRED, scan(token, Gate.ENTRY, now))
        assertEquals(VerifyCode.OK, scan(first, Gate.ENTRY, now))
        assertEquals(VerifyCode.REPLAY, scan(first, Gate.ENTRY, now + 1))
        assertEquals(VerifyCode.STALE_QR, scan(first, Gate.ENTRY, now + 60))
        assertEquals(VerifyCode.OK, scan(TicketQr.dynamicQr(token, tid, phone, now + 60), Gate.EXIT, now + 60))
        assertEquals(VerifyCode.OK, scan(TicketQr.dynamicQr(token, tid, phone, now + 120), Gate.ENTRY, now + 120))
        val a = g.attendance(now - 10).single()
        assertEquals("Nguyễn Văn A", a.holder)
        assertEquals(now, a.firstIn)
        assertEquals(2, a.entries)
    }

    @Test
    fun timing() {
        val signer = KeystoreSigner("givixi_test_signer")
        val report = com.example.givixi.security.DeviceBenchmark.run(signer, 500)
        InstrumentationRegistry.getInstrumentation().sendStatus(0,
            android.os.Bundle().apply { putString("stream", "\n$report\n") })
    }

    @Test
    fun removedKeyIsNoLongerTrusted() = openGate().use { g ->
        val s = SoftwareSigner()
        val now = System.currentTimeMillis() / 1000
        val qr = TicketQr.sign(TicketQr.luotPayload(TicketQr.newTid(), s.kid, "XM-1", "XM", "123", 3000, now), s)
        g.addTrustedKey(s.publicKeyDer, "test")
        assertTrue(g.removeTrustedKey(s.kid))
        assertEquals(VerifyCode.UNKNOWN_KEY, TicketVerifier(g.trustedKeys(), g).verify(qr, Gate.EXIT, now).code)
    }
}
