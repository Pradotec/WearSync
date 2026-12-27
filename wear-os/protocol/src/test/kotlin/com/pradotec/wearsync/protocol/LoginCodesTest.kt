package com.pradotec.wearsync.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LoginCodesTest {
    private fun code(algorithm: LoginCode.Algorithm, length: Int, digits: Int = 8) =
        LoginCode("A", "b", "1234567890".repeat(7).take(length).toByteArray(), digits, 30, algorithm)

    /** The test values of RFC 6238, appendix B. */
    @Test
    fun `gives the codes of the standard`() {
        val sha1 = code(LoginCode.Algorithm.SHA1, 20)
        assertEquals(listOf("94287082", "07081804", "14050471", "89005924", "69279037", "65353130"),
            listOf(59L, 1111111109, 1111111111, 1234567890, 2000000000, 20000000000).map { sha1.at(it * 1_000) })
        assertEquals("46119246", code(LoginCode.Algorithm.SHA256, 32).at(59_000))
        assertEquals("90693936", code(LoginCode.Algorithm.SHA512, 64).at(59_000))
        assertEquals("287082", code(LoginCode.Algorithm.SHA1, 20, digits = 6).at(59_000))
        assertEquals(1_000, sha1.remainingMs(59_000))
    }

    /** The same bytes as in LoginCodesTests.swift. */
    @Test
    fun `reads what the iPhone sends and prints no secret`() {
        val codes = listOf(LoginCode("Été", "b", byteArrayOf(1, 2), 6, 30, LoginCode.Algorithm.SHA1))
        assertEquals("0001" + "0005c38974c3a9" + "000162" + "00020102" + "06" + "001e" + "01", LoginCodes.encode(codes).joinToString("") { "%02x".format(it) })
        assertEquals(codes, LoginCodes.decode(LoginCodes.encode(codes)))
        assertFalse(codes.toString().contains("b"))
        assertEquals(emptyList<LoginCode>(), LoginCodes.decode(LoginCodes.encode(listOf(LoginCode("", "", byteArrayOf(1), 3, 30, LoginCode.Algorithm.SHA1)))))
    }
}
