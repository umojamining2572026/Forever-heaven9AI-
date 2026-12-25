package com.example.auth

import java.security.MessageDigest

object PinSecurityManager {
    const val PIN_LENGTH = 8
    private const val SALT = "fh8_pin_v1:"
    private const val EXPECTED_HASH_HEX =
        "7697cb2dfbcacd4278b9651d8cf81688257a44a798a1ae929b0fd1b57910640e"

    fun verifyPin(candidate: String): Boolean {
        if (candidate.length != PIN_LENGTH || !candidate.all { it.isDigit() }) {
            return false
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((SALT + candidate).toByteArray(Charsets.UTF_8))
        val expected = hexToBytes(EXPECTED_HASH_HEX)
        return MessageDigest.isEqual(digest, expected)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val high = hex[i * 2].digitToInt(16)
            val low = hex[i * 2 + 1].digitToInt(16)
            out[i] = ((high shl 4) + low).toByte()
        }
        return out
    }
}
