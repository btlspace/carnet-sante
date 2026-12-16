package fr.carnetsante.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import fr.carnetsante.core.*
import java.io.File
import java.security.KeyStore
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

/**
 * The key of the vault can no longer be used: Android erases or invalidates a key bound to the lock screen when the lock screen is
 * removed (code, pattern or fingerprint all taken off). The vault cannot be opened again on this installation; only a backup
 * restored on a new installation brings the carnet back (review B3). The screen that explains it waits for the mockup.
 */
class VaultKeyLost(cause: Throwable?) : IllegalStateException(MESSAGE, cause) {
    companion object {
        const val MESSAGE = "La clé du coffre a été effacée par Android, sans doute parce que le verrouillage de l'écran a été retiré. Ce carnet ne peut plus être ouvert sur ce téléphone : réinstallez l'application et restaurez votre dernière sauvegarde."
        /** Whether [error], or one of its causes, says the vault key is lost. */
        fun among(error: Throwable?): Boolean = generateSequence(error) { it.cause }.take(8).any { it is VaultKeyLost }
    }
}

/** BiometricPrompt authenticates the OS credential; only then can this key unwrap the vault. */
class VaultKeys(context: Context) {
    private val base = File(context.noBackupFilesDir, "carnet").apply { mkdirs() }
    private val wrapped = AtomicFile(File(base, "master.key"))
    private val pointer = AtomicFile(File(base, "current"))
    private val alias = "fr.carnetsante.master.v1"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        // The key is gone but the vault it opened is still here: Android erased it (lock screen removed, review B3).
        if (wrapped.baseFile.exists()) throw VaultKeyLost(null)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(30, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
                .setInvalidatedByBiometricEnrollment(false).build()); generateKey()
        }
    }
    fun prepare() { key() }
    fun unlock(): ByteArray = try { unwrap() } catch (e: android.security.keystore.KeyPermanentlyInvalidatedException) { throw VaultKeyLost(e) }
    private fun unwrap(): ByteArray {
        val key = key(); val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        return if (wrapped.baseFile.exists()) {
            val bytes = wrapped.readFully(); require(bytes.size >= 28)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            cipher.updateAAD("CarnetSante/master/v1".toByteArray()); cipher.doFinal(bytes, 12, bytes.size - 12)
        } else {
            val master = Crypto.randomKey()
            cipher.init(Cipher.ENCRYPT_MODE, key); cipher.updateAAD("CarnetSante/master/v1".toByteArray())
            writeAtomic(wrapped, cipher.iv + cipher.doFinal(master)); master
        }
    }
    fun current(): File {
        val name = if (pointer.baseFile.exists()) pointer.readFully().decodeToString() else "initial"
        require(name.matches(Regex("[a-zA-Z0-9-]+")))
        return File(base, name).apply { mkdirs() }
    }
    fun staging(): File = File(base, "generation-${newId()}").apply { mkdirs() }
    fun activate(directory: File) { require(directory.parentFile == base); writeAtomic(pointer, directory.name.toByteArray()) }
    /**
     * The demo vault (mockup rule 29): beside the real vault's folder, never inside it, so that [cleanStaging] never sees it and
     * a restore never replaces it. Its key is derived from the master key for that purpose only.
     */
    fun demoRoot(): File = File(base.parentFile, "carnet-demo").apply { mkdirs() }
    fun deleteDemo() { File(base.parentFile, "carnet-demo").deleteRecursively() }
    fun cleanStaging() { val active = current(); base.listFiles()?.filter { it.isDirectory && it != active }?.forEach { it.deleteRecursively() } }
    private fun writeAtomic(file: AtomicFile, bytes: ByteArray) {
        val out = file.startWrite()
        try { out.write(bytes); file.finishWrite(out) } catch (e: Exception) { file.failWrite(out); throw e }
    }
}
