package com.pradotec.wearsync.protocol

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A P-256 key pair. [publicKey] is the X9.63 uncompressed point, as CryptoKit's `x963Representation`. */
class P256KeyPair private constructor(private val privateKey: PrivateKey, val publicKey: ByteArray) {

    /** ECDH x-coordinate. Throws [WireException] if [peer] is not a valid point. */
    fun agree(peer: ByteArray): ByteArray {
        val key = P256.decodePublic(peer)
        return KeyAgreement.getInstance("ECDH").run {
            init(privateKey)
            doPhase(key, true)
            generateSecret()
        }
    }

    /** `scalar (32) | public key (65)`, for encrypted storage only. */
    fun export(): ByteArray = P256.fixed32((privateKey as ECPrivateKey).s) + publicKey

    companion object {
        fun generate(): P256KeyPair {
            val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
            return P256KeyPair(pair.private, P256.encodePublic(pair.public))
        }

        fun import(bytes: ByteArray): P256KeyPair {
            require(bytes.size == 32 + P256.PUBLIC_KEY_SIZE) { "bad key size" }
            val scalar = BigInteger(1, bytes.copyOf(32))
            val private = KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(scalar, P256.parameters))
            return P256KeyPair(private, bytes.copyOfRange(32, bytes.size))
        }
    }
}

internal object P256 {
    const val PUBLIC_KEY_SIZE = 65

    val parameters: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
            .getParameterSpec(ECParameterSpec::class.java)
    }

    fun encodePublic(key: PublicKey): ByteArray = (key as ECPublicKey).w.let {
        byteArrayOf(4) + fixed32(it.affineX) + fixed32(it.affineY)
    }

    /** Checks the point is on the curve itself: not every provider does (invalid-curve attacks). */
    fun decodePublic(bytes: ByteArray): PublicKey {
        if (bytes.size != PUBLIC_KEY_SIZE || bytes[0] != 4.toByte()) throw WireException("bad public key")
        val x = BigInteger(1, bytes.copyOfRange(1, 33))
        val y = BigInteger(1, bytes.copyOfRange(33, 65))
        val curve = parameters.curve
        val p = (curve.field as ECFieldFp).p
        val rhs = x.pow(3).add(curve.a.multiply(x)).add(curve.b).mod(p)
        if (x >= p || y >= p || y.pow(2).mod(p) != rhs) throw WireException("public key not on curve")
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), parameters))
    }

    fun fixed32(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        return if (bytes.size >= 32) bytes.copyOfRange(bytes.size - 32, bytes.size) else ByteArray(32 - bytes.size) + bytes
    }
}

internal fun sha256(vararg parts: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-256").run { parts.forEach(::update); digest() }

internal fun hmacSha256(key: ByteArray, vararg parts: ByteArray): ByteArray =
    Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); parts.forEach(::update); doFinal() }

internal fun constantTimeEquals(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)

/** HKDF-SHA256 (RFC 5869), checked against the RFC's test vectors. */
internal fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
    val prk = hmacSha256(if (salt.isEmpty()) ByteArray(32) else salt, ikm)
    var block = ByteArray(0)
    var output = ByteArray(0)
    var counter = 1
    while (output.size < length) {
        block = hmacSha256(prk, block, info, byteArrayOf(counter++.toByte()))
        output += block
    }
    return output.copyOf(length)
}

/**
 * The two AES-256-GCM directions of one connection. The nonce is a counter, never random and never reused:
 * keys are fresh for every handshake. A sealed body is `counter u64 | ciphertext | tag`.
 */
internal class SessionCipher(
    private val sendKey: ByteArray,
    private val receiveKey: ByteArray,
    private val sendPrefix: ByteArray,
    private val receivePrefix: ByteArray,
) {
    private var sent = 0L
    private var received = 0L

    fun seal(plaintext: ByteArray): ByteArray {
        val counter = ++sent
        val sealed = gcm(Cipher.ENCRYPT_MODE, sendKey, sendPrefix, counter).doFinal(plaintext)
        return ByteWriter().u64(counter).raw(sealed).toByteArray()
    }

    /** Rejects forged, corrupted, replayed and reordered bodies. */
    fun open(body: ByteArray): ByteArray {
        val reader = ByteReader(body)
        val counter = reader.u64()
        if (counter <= received) throw WireException("replayed packet")
        val plaintext = try {
            gcm(Cipher.DECRYPT_MODE, receiveKey, receivePrefix, counter).doFinal(reader.rest())
        } catch (_: GeneralSecurityException) {
            throw WireException("packet authentication failed")
        }
        received = counter
        return plaintext
    }

    private fun gcm(mode: Int, key: ByteArray, prefix: ByteArray, counter: Long): Cipher {
        val nonce = ByteWriter().raw(prefix).u64(counter).toByteArray()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(byteArrayOf(ProtocolVersion.MAX.toByte(), Packet.SEALED.toByte()))
        }
    }
}
