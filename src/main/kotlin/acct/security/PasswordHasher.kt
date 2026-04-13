package acct.security

import at.favre.lib.crypto.bcrypt.BCrypt
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.security.SecureRandom
import java.util.*

/**
 * ระบบจัดการการเข้ารหัสรหัสผ่าน (Thread-safe)
 * รองรับ BCrypt (Default), AuthMe SHA256, และ Legacy Formats
 */
object PasswordHasher {

    private val random = SecureRandom()
    private const val HEX_CHARS = "0123456789abcdef"

    /**
     * เข้ารหัสรหัสผ่านใหม่สำหรับการสมัครสมาชิก
     */
    fun hashNewPassword(password: String, algorithm: String): String {
        return if (algorithm.equals("SHA256", ignoreCase = true)) {
            hashAuthMeSHA256(password)
        } else {
            // BCrypt 12 rounds เป็นมาตรฐานที่สมดุลระหว่างความไวและความปลอดภัย
            BCrypt.withDefaults().hashToString(12, password.toCharArray())
        }
    }

    /**
     * ตรวจสอบความถูกต้องของรหัสผ่าน
     * ระบบจะทำการตรวจจับ (Auto-detect) อัลกอริทึมจากรูปแบบของ Hash โดยอัตโนมัติ
     */
    fun checkPassword(plainPassword: String, hashedPassword: String?): Boolean {
        if (hashedPassword.isNullOrEmpty()) return false

        return try {
            when {
                // รูปแบบ AuthMe ($SHA$salt$hash)
                hashedPassword.startsWith("\$SHA\$") -> checkAuthMeSHA256(plainPassword, hashedPassword)

                // รูปแบบ BCrypt ($2a$, $2b$, $2y$)
                hashedPassword.startsWith("\$2a\$") ||
                        hashedPassword.startsWith("\$2b\$") ||
                        hashedPassword.startsWith("\$2y\$") -> {
                    BCrypt.verifyer().verify(plainPassword.toCharArray(), hashedPassword).verified
                }

                // รูปแบบ MD5 (32 chars)
                hashedPassword.length == 32 && !hashedPassword.contains("\$") -> {
                    hashMD5(plainPassword).equals(hashedPassword, ignoreCase = true)
                }

                // รูปแบบ Pure SHA256 (64 chars)
                hashedPassword.length == 64 && !hashedPassword.contains("\$") -> {
                    hashSHA256Pure(plainPassword).equals(hashedPassword, ignoreCase = true)
                }

                else -> false
            }
        } catch (e: Exception) {
            false
        }
    }

    // =========================================
    // AuthMe SHA256 ($SHA$salt$hash)
    // =========================================

    private fun hashAuthMeSHA256(password: String): String {
        val salt = generateSalt(16)
        val hash = sha256(sha256(password) + salt)
        return "\$SHA\$$salt\$$hash"
    }

    private fun checkAuthMeSHA256(password: String, hashedPassword: String): Boolean {
        val parts = hashedPassword.split("\$")
        if (parts.size < 4) return false

        val salt = parts[2]
        val expectedHash = parts[3]
        val actualHash = sha256(sha256(password) + salt)

        return expectedHash == actualHash
    }

    // =========================================
    // Hashing Utilities
    // =========================================

    private fun sha256(text: String): String = hashString(text, "SHA-256")
    private fun hashSHA256Pure(text: String): String = hashString(text, "SHA-256")
    private fun hashMD5(text: String): String = hashString(text, "MD5")

    private fun hashString(text: String, algorithm: String): String {
        return try {
            val md = MessageDigest.getInstance(algorithm)
            val bytes = md.digest(text.toByteArray())
            bytes.joinToString("") { "%02x".format(it) } // 🌟 ใช้ String format ที่สั้นและแม่นยำกว่า
        } catch (e: NoSuchAlgorithmException) {
            throw RuntimeException("Critical Error: Algorithm $algorithm not found", e)
        }
    }

    private fun generateSalt(length: Int): String {
        val salt = StringBuilder(length)
        for (i in 0 until length) {
            salt.append(HEX_CHARS[random.nextInt(HEX_CHARS.length)])
        }
        return salt.toString()
    }
}