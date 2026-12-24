package com.warsha.nativeapp.data

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Local app gate. Password material is derived with PBKDF2-HMAC-SHA256; plaintext is never stored. */
object AppPassword {
    private const val ITERATIONS = 160_000
    private const val KEY_BITS = 256

    fun create(password: CharArray): Pair<String, String> {
        require(password.size >= 4) { "كلمة المرور يجب ألا تقل عن 4 أحرف أو أرقام" }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derive(password, salt)
        password.fill('\u0000')
        return Base64.encodeToString(salt, Base64.NO_WRAP) to Base64.encodeToString(hash, Base64.NO_WRAP)
    }

    fun verify(password: CharArray, saltText: String, expectedText: String): Boolean {
        return try {
            val salt = Base64.decode(saltText, Base64.NO_WRAP)
            val expected = Base64.decode(expectedText, Base64.NO_WRAP)
            val actual = derive(password, salt)
            MessageDigest.isEqual(expected, actual)
        } finally { password.fill('\u0000') }
    }

    private fun derive(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }
}
