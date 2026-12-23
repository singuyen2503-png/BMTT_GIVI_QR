package com.example.givixi.security

import java.security.SecureRandom

object TicketQr {
    const val SLOT_SECONDS = 15L
    const val SLOT_TOLERANCE = 1L
    const val CLOCK_SKEW = 60L
    const val VALID_HOURS = 24L
    const val LOT = "NHA CHUNG"

    const val KIND_LUOT = "L"
    const val KIND_THANG = "T"
    const val VT_ELECTRIC = "XE"
    const val VT_MOTORBIKE = "XM"
    const val VT_BICYCLE = "XD"

    private val rng = SecureRandom()

    fun newTid(): String = QrCodec.b64e(ByteArray(12).also { rng.nextBytes(it) })

    fun luotPayload(
        tid: String, kid: String, code: String, vehicle: String, plate: String,
        price: Int, timeSec: Long, validHours: Long = VALID_HOURS
    ): Map<String, Any?> = mapOf(
        "v" to 1, "tid" to tid, "kid" to kid, "k" to KIND_LUOT,
        "ma" to code, "vt" to vehicle, "bs" to plate, "bx" to LOT, "gia" to price,
        "iat" to timeSec, "nbf" to timeSec, "exp" to timeSec + validHours * 3600
    )

    fun sign(payload: Map<String, Any?>, signer: TicketSigner): String {
        require(payload["kid"] == signer.kid) { "kid trong payload không khớp khoá ký" }
        val body = QrCodec.PREFIX + "." + QrCodec.b64e(QrCodec.canonicalJson(payload).toByteArray(Charsets.UTF_8))
        return body + "." + QrCodec.b64e(signer.sign(body.toByteArray(Charsets.US_ASCII)))
    }

    fun currentSlot(nowSec: Long): Long = Math.floorDiv(nowSec, SLOT_SECONDS)

    fun dynamicMessage(tid: String, slot: Long): ByteArray = "VX1-DYN|$tid|$slot".toByteArray(Charsets.US_ASCII)

    fun dynamicQr(staticToken: String, tid: String, holder: TicketSigner, nowSec: Long): String {
        val slot = currentSlot(nowSec)
        return "$staticToken.$slot.${QrCodec.b64e(holder.sign(dynamicMessage(tid, slot)))}"
    }

    fun publicKeyQr(signer: TicketSigner): String = QrCodec.KEY_PREFIX + QrCodec.b64e(signer.publicKeyDer)
}
