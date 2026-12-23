package com.example.givixi.security

import org.json.JSONObject
import java.security.PublicKey

enum class Gate(val label: String) { ENTRY("Cổng vào"), EXIT("Cổng ra") }

enum class VerifyCode(val message: String) {
    OK("Hợp lệ"),
    BAD_FORMAT("Sai định dạng QR"),
    UNKNOWN_KEY("Khoá ký không được tin cậy"),
    BAD_SIGNATURE("Chữ ký không hợp lệ (vé bị sửa hoặc khoá giả)"),
    NOT_YET_VALID("Vé chưa đến thời gian hiệu lực"),
    EXPIRED("Vé đã hết hạn"),
    REVOKED("Vé đã bị thu hồi / báo lỗi"),
    REPLAY("Vé đã được sử dụng"),
    WRONG_GATE("Vé lượt chỉ quét ở cổng ra"),
    DYNAMIC_REQUIRED("Vé tháng: phải đưa QR động trên điện thoại"),
    BAD_HOLDER_SIG("Chữ ký điện thoại chủ xe không hợp lệ"),
    STALE_QR("QR động đã cũ (nghi chụp lại màn hình)")
}

data class VerifyResult(
    val code: VerifyCode,
    val payload: JSONObject? = null,
    val detail: String = "",
    val elapsedMs: Double = 0.0
) {
    val ok get() = code == VerifyCode.OK
}

interface GateStore {
    fun isRevoked(kid: String, tid: String): Boolean
    fun usedAt(tid: String): Long?
    fun slotUsed(tid: String, slot: Long): Boolean
    fun isInside(tid: String): Boolean

    fun commit(gate: Gate, payload: JSONObject, slot: Long?, nowSec: Long)
}

class TicketVerifier(
    private val trust: Map<String, PublicKey>,
    private val store: GateStore
) {
    fun verify(qr: String?, gate: Gate, nowSec: Long = System.currentTimeMillis() / 1000, commit: Boolean = true): VerifyResult {
        val t0 = System.nanoTime()
        val r = doVerify((qr ?: "").trim(), gate, nowSec, commit)
        return r.copy(elapsedMs = (System.nanoTime() - t0) / 1e6)
    }

    private fun doVerify(text: String, gate: Gate, now: Long, commit: Boolean): VerifyResult {
        val parts = text.split('.')
        if ((parts.size != 3 && parts.size != 5) || parts[0] != QrCodec.PREFIX) return VerifyResult(VerifyCode.BAD_FORMAT)

        val payload: JSONObject
        val sig: ByteArray
        val tid: String
        val kid: String
        val nbf: Long
        val exp: Long
        try {
            payload = JSONObject(String(QrCodec.b64d(parts[1]), Charsets.UTF_8))
            sig = QrCodec.b64d(parts[2])
            tid = payload.getString("tid")
            kid = payload.getString("kid")
            nbf = payload.getLong("nbf")
            exp = payload.getLong("exp")
        } catch (e: Exception) {
            return VerifyResult(VerifyCode.BAD_FORMAT)
        }

        val pub = trust[kid] ?: return VerifyResult(VerifyCode.UNKNOWN_KEY)
        val signed = (parts[0] + "." + parts[1]).toByteArray(Charsets.US_ASCII)
        if (!Ecdsa.verify(pub, sig, signed)) return VerifyResult(VerifyCode.BAD_SIGNATURE)

        if (now + TicketQr.CLOCK_SKEW < nbf) return VerifyResult(VerifyCode.NOT_YET_VALID, payload)
        if (now - TicketQr.CLOCK_SKEW > exp) return VerifyResult(VerifyCode.EXPIRED, payload)

        if (store.isRevoked(kid, tid)) return VerifyResult(VerifyCode.REVOKED, payload)

        if (payload.has("hpk")) {
            if (parts.size != 5) return VerifyResult(VerifyCode.DYNAMIC_REQUIRED, payload)
            val slot: Long
            val ok: Boolean
            try {
                slot = parts[3].toLong()
                val hpk = Ecdsa.publicFromRawPoint(QrCodec.b64d(payload.getString("hpk")))
                ok = Ecdsa.verify(hpk, QrCodec.b64d(parts[4]), TicketQr.dynamicMessage(tid, slot))
            } catch (e: Exception) {
                return VerifyResult(VerifyCode.BAD_FORMAT, payload)
            }
            if (!ok) return VerifyResult(VerifyCode.BAD_HOLDER_SIG, payload)
            val cur = TicketQr.currentSlot(now)
            if (Math.abs(cur - slot) > TicketQr.SLOT_TOLERANCE)
                return VerifyResult(VerifyCode.STALE_QR, payload, "khung $slot, hiện tại $cur")
            if (store.slotUsed(tid, slot)) return VerifyResult(VerifyCode.REPLAY, payload, "khung QR này đã được quét")
            val inside = store.isInside(tid)
            if (gate == Gate.ENTRY && inside) return VerifyResult(VerifyCode.REPLAY, payload, "xe của vé này đang ở trong bãi")
            if (gate == Gate.EXIT && !inside) return VerifyResult(VerifyCode.REPLAY, payload, "vé chưa có lượt vào hoặc xe đã ra")
            if (commit) store.commit(gate, payload, slot, now)
            return VerifyResult(VerifyCode.OK, payload)
        }

        if (parts.size != 3) return VerifyResult(VerifyCode.BAD_FORMAT, payload)
        if (gate != Gate.EXIT) return VerifyResult(VerifyCode.WRONG_GATE, payload)
        store.usedAt(tid)?.let {
            return VerifyResult(VerifyCode.REPLAY, payload, "xe đã ra lúc ${java.text.SimpleDateFormat("HH:mm:ss dd/MM").format(java.util.Date(it * 1000))}")
        }
        if (commit) store.commit(gate, payload, null, now)
        return VerifyResult(VerifyCode.OK, payload)
    }
}

data class Crl(val kid: String, val version: Long, val issuedAt: Long, val revoked: List<String>) {
    companion object {

        fun parseAndVerify(qrOrJson: String, trust: Map<String, PublicKey>): Crl? = try {
            val json = if (qrOrJson.startsWith(QrCodec.CRL_PREFIX))
                String(QrCodec.b64d(qrOrJson.removePrefix(QrCodec.CRL_PREFIX)), Charsets.UTF_8) else qrOrJson
            val o = JSONObject(json)
            val body = o.getJSONObject("body")
            val arr = body.getJSONArray("revoked")
            val revoked = (0 until arr.length()).map { arr.getString(it) }
            val kid = body.getString("kid")

            val canonical = QrCodec.canonicalJson(mapOf(
                "v" to body.getInt("v"), "kid" to kid, "ver" to body.getLong("ver"),
                "iat" to body.getLong("iat"), "revoked" to revoked
            ))
            val pub = trust[kid]
            if (pub != null && Ecdsa.verify(pub, QrCodec.b64d(o.getString("sig")), canonical.toByteArray(Charsets.UTF_8)))
                Crl(kid, body.getLong("ver"), body.getLong("iat"), revoked) else null
        } catch (e: Exception) {
            null
        }
    }
}
