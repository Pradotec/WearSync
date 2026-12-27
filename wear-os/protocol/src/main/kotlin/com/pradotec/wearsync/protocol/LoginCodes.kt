package com.pradotec.wearsync.protocol

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** An account protected by codes that change every [periodSeconds] (TOTP, RFC 6238). Compared by content, never logged. */
class LoginCode(val issuer: String, val account: String, val secret: ByteArray, val digits: Int, val periodSeconds: Int, val algorithm: Algorithm) {
    /** In the order of the protocol. */
    enum class Algorithm(val hmac: String) { SHA1("HmacSHA1"), SHA256("HmacSHA256"), SHA512("HmacSHA512") }

    fun at(nowMs: Long): String {
        val counter = nowMs / 1_000 / periodSeconds
        val mac = Mac.getInstance(algorithm.hmac)
        mac.init(SecretKeySpec(secret, algorithm.hmac))
        val hash = mac.doFinal(ByteWriter().u64(counter).toByteArray())
        val offset = hash.last().toInt() and 0xF
        val number = ByteReader(hash.copyOfRange(offset, offset + 4)).u32() and 0x7FFF_FFFF
        return (number % POWERS[digits]).toString().padStart(digits, '0')
    }

    /** Until the next code. */
    fun remainingMs(nowMs: Long) = periodSeconds * 1_000L - nowMs % (periodSeconds * 1_000L)

    override fun equals(other: Any?) = other is LoginCode && issuer == other.issuer && account == other.account &&
        secret.contentEquals(other.secret) && digits == other.digits && periodSeconds == other.periodSeconds && algorithm == other.algorithm

    override fun hashCode() = 31 * issuer.hashCode() + secret.contentHashCode()
    override fun toString() = "LoginCode"

    companion object {
        private val POWERS = LongArray(11).also { powers -> powers[0] = 1; for (i in 1..10) powers[i] = powers[i - 1] * 10 }
    }
}

/** Each LOGIN_CODES message replaces those of the watch. */
object LoginCodes {
    private const val MAX = 50

    fun encode(codes: List<LoginCode>): ByteArray = ByteWriter().u16(codes.size).apply {
        codes.forEach { string(it.issuer).string(it.account).u16(it.secret.size).raw(it.secret).u8(it.digits).u16(it.periodSeconds).u8(it.algorithm.ordinal + 1) }
    }.toByteArray()

    fun decode(bytes: ByteArray): List<LoginCode> = ByteReader(bytes).run {
        List(u16()) {
            val issuer = string()
            val account = string()
            val secret = raw(u16())
            val digits = u8()
            val period = u16()
            val algorithm = LoginCode.Algorithm.entries.getOrNull(u8() - 1)
            if (secret.isEmpty() || digits !in 6..10 || period == 0 || algorithm == null) null else LoginCode(issuer, account, secret, digits, period, algorithm)
        }
    }.filterNotNull().take(MAX)
}
