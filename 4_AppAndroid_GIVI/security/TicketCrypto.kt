package com.example.givixi.security

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec

interface TicketSigner {
    val publicKeyDer: ByteArray
    val kid: String get() = QrCodec.keyId(publicKeyDer)
    fun sign(data: ByteArray): ByteArray
}

class SoftwareSigner(private val keyPair: KeyPair = Ecdsa.generate()) : TicketSigner {
    override val publicKeyDer: ByteArray = keyPair.public.encoded
    override fun sign(data: ByteArray): ByteArray = Ecdsa.sign(keyPair.private, data)
}

class KeystoreSigner(private val alias: String = "givixi_ticket_signer") : TicketSigner {
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    init {
        if (!keyStore.containsAlias(alias)) {
            val spec = android.security.keystore.KeyGenParameterSpec.Builder(
                alias, android.security.keystore.KeyProperties.PURPOSE_SIGN
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(android.security.keystore.KeyProperties.DIGEST_SHA256)
                .build()
            KeyPairGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
                .apply { initialize(spec) }
                .generateKeyPair()
        }
    }

    override val publicKeyDer: ByteArray by lazy { keyStore.getCertificate(alias).publicKey.encoded }

    override fun sign(data: ByteArray): ByteArray {
        val priv = keyStore.getKey(alias, null) as PrivateKey
        return Ecdsa.sign(priv, data)
    }
}

object Ecdsa {
    private const val ALG = "SHA256withECDSA"

    private val P256_SPKI_PREFIX = hex("3059301306072a8648ce3d020106082a8648ce3d030107034200")

    fun generate(): KeyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
    }.generateKeyPair()

    fun sign(priv: PrivateKey, data: ByteArray): ByteArray =
        Signature.getInstance(ALG).run { initSign(priv); update(data); sign() }

    fun verify(pub: PublicKey, sig: ByteArray, data: ByteArray): Boolean = try {
        Signature.getInstance(ALG).run { initVerify(pub); update(data); verify(sig) }
    } catch (e: Exception) {
        false
    }

    fun publicFromDer(der: ByteArray): PublicKey =
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(der))

    fun publicFromRawPoint(point: ByteArray): PublicKey {
        require(point.size == 65 && point[0] == 4.toByte()) { "khoá điểm EC không hợp lệ" }
        return publicFromDer(P256_SPKI_PREFIX + point)
    }

    fun rawPoint(pub: PublicKey): ByteArray {
        val der = pub.encoded
        return der.copyOfRange(der.size - 65, der.size)
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
}
