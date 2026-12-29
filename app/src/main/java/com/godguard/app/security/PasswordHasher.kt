package com.godguard.app.security

import java.security.MessageDigest
import java.security.SecureRandom

data class HashedSecret(
    val hashHex: String,
    val saltHex: String
)

// Precomputed salted SHA-256 hash for the initial offline emergency God Password.
// Stored exclusively as salt + digest; rotatable via local Maintenance or remote Admin panel.
val DEFAULT_GOD_PASSWORD_HASH = HashedSecret(
    hashHex = "415bed84f8fac3c92025f05131fbcf2becf9691bdc7036425d9eabd06da0541d",
    saltHex = "d15ea13155b0e094807bee194fec9d6e"
)

object PasswordHasher {
    private val random = SecureRandom()

    fun generateSaltHex(bytes: Int = 16): String {
        val salt = ByteArray(bytes)
        random.nextBytes(salt)
        return salt.joinToString("") { "%02x".format(it) }
    }

    fun hash(secret: String, saltHex: String = generateSaltHex()): HashedSecret {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$saltHex:$secret".toByteArray(Charsets.UTF_8))
        return HashedSecret(
            hashHex = digest.joinToString("") { "%02x".format(it) },
            saltHex = saltHex
        )
    }

    fun verify(secret: String, expected: HashedSecret): Boolean {
        if (secret.isEmpty() || expected.hashHex.isEmpty() || expected.saltHex.isEmpty()) {
            return false
        }
        val actual = hash(secret, expected.saltHex).hashHex
        return MessageDigest.isEqual(
            actual.toByteArray(Charsets.UTF_8),
            expected.hashHex.lowercase().toByteArray(Charsets.UTF_8)
        )
    }
}
