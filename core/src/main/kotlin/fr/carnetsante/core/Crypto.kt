package fr.carnetsante.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

object Crypto {
    fun randomBytes(size: Int) = ByteArray(size).also { SecureRandom().nextBytes(it) }
    fun randomKey() = randomBytes(32)
    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    fun derive(master: ByteArray, purpose: String): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(master, "HmacSHA256")); doFinal("CarnetSante/v1/$purpose".toByteArray())
    }
    fun encrypt(key: ByteArray, plaintext: ByteArray, context: String): ByteArray {
        val iv = randomBytes(12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(context.toByteArray(Charsets.UTF_8))
        return iv + cipher.doFinal(plaintext)
    }
    fun decrypt(key: ByteArray, encrypted: ByteArray, context: String): ByteArray {
        require(encrypted.size >= 28) { "Données chiffrées tronquées." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, encrypted.copyOfRange(0, 12)))
        cipher.updateAAD(context.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(encrypted, 12, encrypted.size - 12)
    }
    fun passwordKey(password: CharArray, salt: ByteArray): ByteArray {
        val generator = Argon2BytesGenerator()
        generator.init(Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13).withSalt(salt).withMemoryAsKB(65536).withIterations(3).withParallelism(1).build())
        return ByteArray(32).also { generator.generateBytes(password, it) }
    }
}
