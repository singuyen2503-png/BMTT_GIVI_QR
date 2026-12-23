package com.example.givixi.security

import org.json.JSONObject

object DeviceBenchmark {
    fun run(signer: TicketSigner, n: Int): String {
        val trust = mapOf(signer.kid to Ecdsa.publicFromDer(signer.publicKeyDer))
        val store = object : GateStore {
            val used = HashSet<String>()
            override fun isRevoked(kid: String, tid: String) = false
            override fun usedAt(tid: String): Long? = if (tid in used) 0L else null
            override fun slotUsed(tid: String, slot: Long) = false
            override fun isInside(tid: String) = false
            override fun commit(gate: Gate, payload: JSONObject, slot: Long?, nowSec: Long) { used += payload.getString("tid") }
        }
        val verifier = TicketVerifier(trust, store)
        val now = System.currentTimeMillis() / 1000

        val sign = ArrayList<Double>(n)
        val tokens = ArrayList<String>(n)
        repeat(n) { i ->
            val p = TicketQr.luotPayload(TicketQr.newTid(), signer.kid, "XM-BENCH-$i", "XM", "123", 3000, now)
            val t0 = System.nanoTime()
            tokens += TicketQr.sign(p, signer)
            sign += (System.nanoTime() - t0) / 1e6
        }
        val verify = tokens.map { verifier.verify(it, Gate.EXIT, now).also { r -> check(r.ok) { r.code.name } }.elapsedMs }
        val replay = tokens.map { verifier.verify(it, Gate.EXIT, now).also { r -> check(r.code == VerifyCode.REPLAY) }.elapsedMs }

        fun s(name: String, xs: List<Double>): String {
            val v = xs.sorted()
            return "%-38s mean %.3f ms | median %.3f | p95 %.3f".format(name, v.average(), v[v.size / 2], v[v.size * 95 / 100])
        }
        return listOf(
            "Thiết bị: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE} (n=$n)",
            s("Ký vé (Android Keystore ES256)", sign),
            s("Xác minh vé + chống dùng lại", verify),
            s("Từ chối vé dùng lại", replay),
            "Độ dài QR: ${tokens.first().length} ký tự"
        ).joinToString("\n")
    }
}
