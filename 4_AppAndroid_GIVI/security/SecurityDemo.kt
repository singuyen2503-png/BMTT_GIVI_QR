package com.example.givixi.security

import org.json.JSONObject

data class AttackResult(val name: String, val expected: VerifyCode, val actual: VerifyCode, val elapsedMs: Double) {
    val pass get() = expected == actual
}

object SecurityDemo {
    private class MemoryStore : GateStore {
        val revoked = HashSet<String>()
        private val used = HashMap<String, Long>()
        private val slots = HashSet<Pair<String, Long>>()
        private val inside = HashSet<String>()
        override fun isRevoked(kid: String, tid: String) = tid in revoked
        override fun usedAt(tid: String) = used[tid]
        override fun slotUsed(tid: String, slot: Long) = (tid to slot) in slots
        override fun isInside(tid: String) = tid in inside
        override fun commit(gate: Gate, payload: JSONObject, slot: Long?, nowSec: Long) {
            val tid = payload.getString("tid")
            if (slot == null) { used[tid] = nowSec; return }
            slots += tid to slot
            if (gate == Gate.ENTRY) inside += tid else inside -= tid
        }
    }

    fun run(signer: TicketSigner, now: Long = System.currentTimeMillis() / 1000): List<AttackResult> {
        val store = MemoryStore()
        val verifier = TicketVerifier(mapOf(signer.kid to Ecdsa.publicFromDer(signer.publicKeyDer)), store)
        val attacker = SoftwareSigner()
        val out = ArrayList<AttackResult>()

        fun payload(kid: String = signer.kid, time: Long = now) =
            TicketQr.luotPayload(TicketQr.newTid(), kid, "XM-THU-001", TicketQr.VT_MOTORBIKE, "123", 3000, time)
        fun check(name: String, qr: String, expected: VerifyCode, gate: Gate = Gate.EXIT, at: Long = now) {
            val r = verifier.verify(qr, gate, at)
            out += AttackResult(name, expected, r.code, r.elapsedMs)
        }

        fun tamper(token: String, from: String, to: String): String {
            val p = token.split('.')
            val json = String(QrCodec.b64d(p[1]), Charsets.UTF_8)
            check(from in json)
            return "${p[0]}.${QrCodec.b64e(json.replace(from, to).toByteArray(Charsets.UTF_8))}.${p[2]}"
        }

        val real = TicketQr.sign(payload(), signer)
        check("Vé thật, quét lần đầu", real, VerifyCode.OK)
        check("Chụp lại vé, dùng lần hai", real, VerifyCode.REPLAY)

        val other = TicketQr.sign(payload(), signer)
        check("Sửa biển số trong QR", tamper(other, "\"bs\":\"123\"", "\"bs\":\"999\""), VerifyCode.BAD_SIGNATURE)
        val exp = now + TicketQr.VALID_HOURS * 3600
        check("Sửa hạn dùng của vé", tamper(other, "\"exp\":$exp", "\"exp\":${exp + 864000}"), VerifyCode.BAD_SIGNATURE)
        check("Vé đã hết hạn", TicketQr.sign(payload(time = now - 2 * TicketQr.VALID_HOURS * 3600), signer), VerifyCode.EXPIRED)

        check("Vé ký bằng khoá giả", TicketQr.sign(payload(attacker.kid), attacker), VerifyCode.UNKNOWN_KEY)
        val body = QrCodec.PREFIX + "." + QrCodec.b64e(QrCodec.canonicalJson(payload()).toByteArray(Charsets.UTF_8))
        check("Khoá giả mạo danh mã khoá thật", body + "." + QrCodec.b64e(attacker.sign(body.toByteArray(Charsets.US_ASCII))),
            VerifyCode.BAD_SIGNATURE)

        val revoked = payload()
        store.revoked += revoked.getValue("tid") as String
        check("Vé đã bị thu hồi", TicketQr.sign(revoked, signer), VerifyCode.REVOKED)

        val phone = SoftwareSigner()
        val monthly = payload() + mapOf("k" to TicketQr.KIND_THANG,
            "hpk" to QrCodec.b64e(Ecdsa.rawPoint(Ecdsa.publicFromDer(phone.publicKeyDer))))
        val tid = monthly.getValue("tid") as String
        val token = TicketQr.sign(monthly, signer)
        val dynamic = TicketQr.dynamicQr(token, tid, phone, now)
        check("Vé tháng: QR động đúng điện thoại", dynamic, VerifyCode.OK, Gate.ENTRY)
        check("Vé tháng: ảnh chụp màn hình cũ 60 giây", dynamic, VerifyCode.STALE_QR, at = now + 60)
        check("Vé tháng: ký bằng điện thoại khác", TicketQr.dynamicQr(token, tid, attacker, now), VerifyCode.BAD_HOLDER_SIG)
        return out
    }
}
