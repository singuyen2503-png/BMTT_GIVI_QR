package com.example.givixi.security

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class InteropTest {
    private val fixture = File("src/test/resources/python_fixture.json")

    @Test
    fun verifiesTicketsSignedByPythonAdmin() {
        assumeTrue("chưa có python_fixture.json", fixture.exists())
        val d = JSONObject(fixture.readText())
        val now = d.getLong("now")
        val der = QrCodec.b64d(d.getString("key_qr").removePrefix(QrCodec.KEY_PREFIX))
        val trust = mapOf(QrCodec.keyId(der) to Ecdsa.publicFromDer(der))
        val store = MemoryStore()
        val v = TicketVerifier(trust, store)

        assertEquals(VerifyCode.OK, v.verify(d.getString("luot"), Gate.EXIT, now).code)
        assertEquals(VerifyCode.REPLAY, v.verify(d.getString("luot"), Gate.EXIT, now).code)
        assertEquals(VerifyCode.OK, v.verify(d.getString("thang_dynamic"), Gate.ENTRY, now).code)
        assertEquals(VerifyCode.STALE_QR, v.verify(d.getString("thang_dynamic"), Gate.EXIT, now + 120).code)

        val crl = Crl.parseAndVerify(d.getString("crl_qr"), trust)
        assertNotNull("CRL do Python ký phải hợp lệ", crl)
        store.revoked = crl!!.revoked.toSet()
        assertEquals(VerifyCode.REVOKED, v.verify(d.getString("revoked_token"), Gate.EXIT, now).code)
        println("Interop Python -> Kotlin: vé lượt, vé tháng QR động, CRL đều xác minh đúng")
    }

    @Test
    fun writesTicketSignedByAppForPython() {
        val signer = SoftwareSigner()
        val now = System.currentTimeMillis() / 1000
        val token = TicketQr.sign(
            TicketQr.luotPayload(TicketQr.newTid(), signer.kid, "XĐ-281126-007", TicketQr.VT_ELECTRIC, "", 2000, now), signer)
        val p = token.split('.').toMutableList()
        p[1] = QrCodec.b64e(String(QrCodec.b64d(p[1])).replace("\"gia\":2000", "\"gia\":0").toByteArray())
        File("build/reports").mkdirs()
        File("build/reports/kotlin_fixture.json").writeText(JSONObject(mapOf(
            "now" to now, "key_qr" to TicketQr.publicKeyQr(signer), "token" to token, "tampered" to p.joinToString(".")
        )).toString(1))
    }
}
