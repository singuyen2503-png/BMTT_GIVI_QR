package com.example.givixi.security

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MemoryStore(var revoked: Set<String> = emptySet()) : GateStore {
    val used = HashMap<String, Long>()
    val slots = HashSet<Pair<String, Long>>()
    val inside = HashMap<String, Boolean>()
    override fun isRevoked(kid: String, tid: String) = tid in revoked
    override fun usedAt(tid: String) = used[tid]
    override fun slotUsed(tid: String, slot: Long) = (tid to slot) in slots
    override fun isInside(tid: String) = inside[tid] == true
    override fun commit(gate: Gate, payload: JSONObject, slot: Long?, nowSec: Long) {
        val tid = payload.getString("tid")
        if (slot == null) used[tid] = nowSec else { slots += tid to slot; inside[tid] = gate == Gate.ENTRY }
    }
}

class TicketSecurityTest {
    private val issuer = SoftwareSigner()
    private val now = 1_800_000_000L
    private val report = StringBuilder()

    private fun ticket(tid: String = TicketQr.newTid(), plate: String = "123", vt: String = "XM",
                       time: Long = now, signer: TicketSigner = issuer) =
        TicketQr.sign(TicketQr.luotPayload(tid, signer.kid, "XM-281126-001", vt, plate, 3000, time), signer)

    private fun verifier(store: GateStore = MemoryStore(), trust: Map<String, java.security.PublicKey> =
        mapOf(issuer.kid to Ecdsa.publicFromDer(issuer.publicKeyDer))) = TicketVerifier(trust, store)

    private fun tamper(token: String, key: String, value: Any): String {
        val p = token.split('.').toMutableList()
        val o = JSONObject(String(QrCodec.b64d(p[1]), Charsets.UTF_8))
        val m = o.keys().asSequence().associateWith { o.get(it) }.toMutableMap()
        m[key] = value
        p[1] = QrCodec.b64e(QrCodec.canonicalJson(m).toByteArray(Charsets.UTF_8))
        return p.joinToString(".")
    }

    private val rows = mutableListOf<String>()
    private fun expect(group: String, case: String, expected: VerifyCode, r: VerifyResult) {
        rows += "| $group | $case | `${expected.name}` | `${r.code.name}` | ${if (r.code == expected) "Đạt" else "Không đạt"} |"
        assertEquals("$group / $case", expected, r.code)
    }

    @Test
    fun codecRoundTrip() {
        for (n in 0..40) {
            val b = ByteArray(n) { (it * 37 + 11).toByte() }
            assertTrue(b.contentEquals(QrCodec.b64d(QrCodec.b64e(b))))
        }
        assertEquals("{\"a\":1,\"b\":\"Xe điện\\n\",\"c\":[\"x\",\"y\"]}",
            QrCodec.canonicalJson(mapOf("c" to listOf("x", "y"), "b" to "Xe điện\n", "a" to 1)))
    }

    @Test
    fun securityScenariosAndTiming() {
        val gateOut = Gate.EXIT

        val store = MemoryStore()
        val v = verifier(store)
        val t1 = ticket()
        expect("0. Đối chứng", "Vé lượt xe máy hợp lệ ở cổng ra", VerifyCode.OK, v.verify(t1, gateOut, now + 3600))

        val t2 = ticket()
        expect("1. QR bị sửa", "Đổi 3 số biển số", VerifyCode.BAD_SIGNATURE, v.verify(tamper(t2, "bs", "999"), gateOut, now))
        expect("1. QR bị sửa", "Đổi xe máy -> xe điện (giá rẻ hơn)", VerifyCode.BAD_SIGNATURE, v.verify(tamper(t2, "vt", "XE"), gateOut, now))
        expect("1. QR bị sửa", "Kéo dài hạn exp 30 ngày", VerifyCode.BAD_SIGNATURE, v.verify(tamper(t2, "exp", now + 30 * 86400), gateOut, now))
        expect("1. QR bị sửa", "Đổi mã vé tid", VerifyCode.BAD_SIGNATURE, v.verify(tamper(t2, "tid", TicketQr.newTid()), gateOut, now))
        val sigFlip = t2.split('.').toMutableList().also {
            val s = QrCodec.b64d(it[2]); s[10] = (s[10].toInt() xor 1).toByte(); it[2] = QrCodec.b64e(s)
        }.joinToString(".")
        expect("1. QR bị sửa", "Lật 1 bit chữ ký", VerifyCode.BAD_SIGNATURE, v.verify(sigFlip, gateOut, now))
        expect("1. QR bị sửa", "Cắt cụt chuỗi", VerifyCode.BAD_SIGNATURE, v.verify(t2.dropLast(8), gateOut, now))
        expect("1. QR bị sửa", "Chuỗi rác", VerifyCode.BAD_FORMAT, v.verify("https://example.com/ve", gateOut, now))

        val t3 = ticket()
        expect("2. Dùng lại", "Lần 1 lấy xe", VerifyCode.OK, v.verify(t3, gateOut, now + 600))
        expect("2. Dùng lại", "Lần 2 bằng bản chụp của cùng vé", VerifyCode.REPLAY, v.verify(t3, gateOut, now + 900))
        expect("2. Dùng lại", "Vé lượt quét ở cổng vào", VerifyCode.WRONG_GATE, v.verify(ticket(), Gate.ENTRY, now))

        val holder = SoftwareSigner()
        val ptid = TicketQr.newTid()
        val pass = TicketQr.sign(mapOf("v" to 1, "tid" to ptid, "kid" to issuer.kid, "k" to "T", "vt" to "XM",
            "bs" to "29B1-246.80", "bx" to "TTGD59", "nm" to "Nguyễn Văn A", "iat" to now, "nbf" to now,
            "exp" to now + 30 * 86400,
            "hpk" to QrCodec.b64e(Ecdsa.rawPoint(Ecdsa.publicFromDer(holder.publicKeyDer)))), issuer)
        val q0 = TicketQr.dynamicQr(pass, ptid, holder, now)
        expect("2. Dùng lại", "Vé tháng: đưa phần tĩnh", VerifyCode.DYNAMIC_REQUIRED, v.verify(pass, Gate.ENTRY, now))
        expect("2. Dùng lại", "Vé tháng: vào bằng QR động", VerifyCode.OK, v.verify(q0, Gate.ENTRY, now))
        expect("2. Dùng lại", "Vé tháng: quét lại cùng khung", VerifyCode.REPLAY, v.verify(q0, Gate.ENTRY, now + 1))
        expect("2. Dùng lại", "Vé tháng: QR mới khi xe đang trong bãi", VerifyCode.REPLAY,
            v.verify(TicketQr.dynamicQr(pass, ptid, holder, now + 40), Gate.ENTRY, now + 40))
        expect("2. Dùng lại", "Vé tháng: ảnh chụp màn hình sau 60 s", VerifyCode.STALE_QR, v.verify(q0, gateOut, now + 60))
        expect("2. Dùng lại", "Vé tháng: tự ký khung bằng điện thoại khác", VerifyCode.BAD_HOLDER_SIG,
            v.verify(TicketQr.dynamicQr(pass, ptid, SoftwareSigner(), now + 120), gateOut, now + 120))
        expect("2. Dùng lại", "Vé tháng: ra bằng QR mới", VerifyCode.OK,
            v.verify(TicketQr.dynamicQr(pass, ptid, holder, now + 3600), gateOut, now + 3600))
        expect("2. Dùng lại", "Vé tháng: ra lần 2", VerifyCode.REPLAY,
            v.verify(TicketQr.dynamicQr(pass, ptid, holder, now + 3700), gateOut, now + 3700))

        expect("3. Hết hạn", "Vé lượt quá 24 giờ", VerifyCode.EXPIRED, v.verify(ticket(), gateOut, now + 25 * 3600))
        expect("3. Hết hạn", "Vé có giờ vào ở tương lai (nbf)", VerifyCode.NOT_YET_VALID, v.verify(ticket(time = now + 3600), gateOut, now))

        val fake = SoftwareSigner()
        expect("4. Khoá giả", "Ký bằng khoá giả, kid của kẻ giả", VerifyCode.UNKNOWN_KEY, v.verify(ticket(signer = fake), gateOut, now))
        val p = TicketQr.luotPayload(TicketQr.newTid(), issuer.kid, "XM-281126-999", "XM", "777", 3000, now)
        val body = "VX1." + QrCodec.b64e(QrCodec.canonicalJson(p).toByteArray())
        expect("4. Khoá giả", "Ký bằng khoá giả, mạo danh kid thật", VerifyCode.BAD_SIGNATURE,
            v.verify(body + "." + QrCodec.b64e(fake.sign(body.toByteArray())), gateOut, now))
        expect("4. Khoá giả", "Chữ ký rỗng / toàn 0", VerifyCode.BAD_SIGNATURE, v.verify(body + "." + QrCodec.b64e(ByteArray(64)), gateOut, now))

        val rtid = TicketQr.newTid()
        store.revoked = setOf(rtid, ptid)
        expect("5. Thu hồi", "Vé lượt bị đánh dấu VÉ LỖI", VerifyCode.REVOKED, v.verify(ticket(tid = rtid), gateOut, now))
        expect("5. Thu hồi", "Vé tháng bị huỷ", VerifyCode.REVOKED,
            v.verify(TicketQr.dynamicQr(pass, ptid, holder, now + 7200), Gate.ENTRY, now + 7200))

        val trust = mapOf(issuer.kid to Ecdsa.publicFromDer(issuer.publicKeyDer))
        fun crlJson(signer: TicketSigner, kid: String, ver: Long): String {
            val b = mapOf("v" to 1, "kid" to kid, "ver" to ver, "iat" to now, "revoked" to listOf("a", "b"))
            return QrCodec.canonicalJson(mapOf("body" to b, "sig" to QrCodec.b64e(signer.sign(QrCodec.canonicalJson(b).toByteArray()))))
        }
        assertNotNull(Crl.parseAndVerify(crlJson(issuer, issuer.kid, 2), trust))
        assertNull(Crl.parseAndVerify(crlJson(fake, issuer.kid, 99), trust))
        rows += "| 5. Thu hồi | CRL ký bằng khoá giả | `rejected` | `rejected` | Đạt |"

        val n = 2000
        val tokens = (0 until n).map { ticket() }
        val vt = verifier(MemoryStore())
        repeat(200) { vt.verify(tokens[it], gateOut, now, commit = false) }
        val tSign = (0 until n).map {
            val t0 = System.nanoTime(); ticket(); (System.nanoTime() - t0) / 1e6
        }
        val tVerify = tokens.map { vt.verify(it, gateOut, now).elapsedMs }
        val tReplay = tokens.map { vt.verify(it, gateOut, now).elapsedMs }
        val tDyn = (0 until n).map {
            val h = SoftwareSigner(); val id = TicketQr.newTid()
            val pt = TicketQr.sign(mapOf("v" to 1, "tid" to id, "kid" to issuer.kid, "k" to "T", "vt" to "XM", "bs" to "x",
                "bx" to "TTGD59", "iat" to now, "nbf" to now, "exp" to now + 86400,
                "hpk" to QrCodec.b64e(Ecdsa.rawPoint(Ecdsa.publicFromDer(h.publicKeyDer)))), issuer)
            vt.verify(TicketQr.dynamicQr(pt, id, h, now), Gate.ENTRY, now).also { r -> assertEquals(VerifyCode.OK, r.code) }.elapsedMs
        }

        fun stat(name: String, xs: List<Double>): String {
            val s = xs.sorted()
            return "| $name | %.4f | %.4f | %.4f | %.4f |".format(s.average(), s[s.size / 2], s[(s.size * 95) / 100], s.last())
        }
        report.appendLine("# Thực nghiệm phía app GIVI (Kotlin, JVM ${System.getProperty("java.version")})").appendLine()
        report.appendLine("Độ dài QR vé lượt: ${t1.length} ký tự; vé tháng (QR động): ${q0.length} ký tự").appendLine()
        report.appendLine("## Kịch bản an ninh: ${rows.count { it.contains("Đạt") }}/${rows.size} đạt").appendLine()
        report.appendLine("| Nhóm | Kịch bản | Kỳ vọng | Kết quả | Đạt |").appendLine("|---|---|---|---|---|")
        rows.forEach { report.appendLine(it) }
        report.appendLine().appendLine("## Thời gian (ms, n = $n)").appendLine()
        report.appendLine("| Phép đo | Trung bình | Trung vị | p95 | Max |").appendLine("|---|---|---|---|---|")
        report.appendLine(stat("Ký vé lượt ES256", tSign))
        report.appendLine(stat("Xác minh vé lượt + chống dùng lại", tVerify))
        report.appendLine(stat("Từ chối vé dùng lại", tReplay))
        report.appendLine(stat("Xác minh vé tháng (2 chữ ký)", tDyn))
        File("build/reports").mkdirs()
        File("build/reports/qr_security_report.md").writeText(report.toString())
        println(report)
    }
}
