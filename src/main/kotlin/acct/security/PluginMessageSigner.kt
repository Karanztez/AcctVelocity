package acct.security

import com.google.common.io.ByteArrayDataOutput
import com.google.common.io.ByteStreams
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * HMAC-SHA256 signatures for the `acct:api` plugin channel.
 * Must stay in lock-step with AcctMN's PluginMessageSigner.
 */
object PluginMessageSigner {

    const val PLACEHOLDER_SECRET = "YOUR_SECRET_KEY_HERE"
    const val MAX_AGE_MS = 5_000L
    private const val HMAC_ALG = "HmacSHA256"

    fun isSecretConfigured(secret: String?): Boolean {
        return !secret.isNullOrBlank() && secret != PLACEHOLDER_SECRET
    }

    fun sign(secret: String, vararg parts: String): String {
        val mac = Mac.getInstance(HMAC_ALG)
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), HMAC_ALG))
        val digest = mac.doFinal(parts.joinToString("|").toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verify(secret: String, providedHex: String, vararg parts: String): Boolean {
        if (!isSecretConfigured(secret) || providedHex.isBlank()) return false
        val expected = sign(secret, *parts)
        val a = expected.hexToBytes() ?: return false
        val b = providedHex.lowercase().hexToBytes() ?: return false
        return MessageDigest.isEqual(a, b)
    }

    fun writeSigned(secret: String, subChannel: String, vararg payload: String): ByteArray {
        val timestamp = System.currentTimeMillis()
        val hmac = sign(secret, subChannel, timestamp.toString(), *payload)
        val out: ByteArrayDataOutput = ByteStreams.newDataOutput()
        out.writeUTF(subChannel)
        out.writeLong(timestamp)
        out.writeUTF(hmac)
        payload.forEach { out.writeUTF(it) }
        return out.toByteArray()
    }

    private fun String.hexToBytes(): ByteArray? {
        if (length % 2 != 0) return null
        return try {
            ByteArray(length / 2) { i ->
                substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: NumberFormatException) {
            null
        }
    }
}
