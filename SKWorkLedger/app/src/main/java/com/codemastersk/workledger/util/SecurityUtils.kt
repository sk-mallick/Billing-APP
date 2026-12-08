package com.codemastersk.workledger.util

import java.security.MessageDigest

object SecurityUtils {

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun hashPin(pin: String): String {
        if (pin.isBlank()) return ""
        return sha256Hex("SKWorkLedger::PIN::$pin".toByteArray(Charsets.UTF_8))
    }

    fun verifyPin(rawPin: String, storedHash: String): Boolean {
        if (storedHash.isBlank()) return true
        return hashPin(rawPin) == storedHash
    }
}
