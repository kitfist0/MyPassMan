package my.passman.data.bitwarden

import my.passman.data.crypto.Argon2id
import org.bouncycastle.crypto.PBEParametersGenerator
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.util.encoders.Base64
import java.security.MessageDigest
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Opens a Bitwarden export protected by a file password. The password and the file's salt (its
 * text, as is) make a key by the file's KDF, which HKDF stretches into an AES key and an HMAC key;
 * every encrypted value is "2.iv|ciphertext|mac", AES-256-CBC checked by HMAC-SHA256.
 *
 * Slow by design (the KDF): never call it on the main thread.
 */
internal object BitwardenCrypto {
    /**
     * The export's vault, as the JSON an unprotected export would hold.
     * @throws BadPaddingException if [password] is not the file's.
     * @throws IllegalArgumentException if the file is not one this reads.
     */
    fun decrypt(
        header: BitwardenHeader,
        password: CharArray,
    ): String {
        val salt = requireNotNull(header.salt) { "No salt in the export" }.toByteArray(Charsets.UTF_8)
        val validation = requireNotNull(header.encKeyValidation) { "No key check in the export" }
        val data = requireNotNull(header.data) { "No data in the export" }
        val master = deriveKey(header, password, salt)
        val encKey = hkdfExpand(master, "enc")
        val macKey = hkdfExpand(master, "mac")
        master.fill(0)
        try {
            // Its content means nothing; that it opens proves the password before the vault is read.
            decryptString(validation, encKey, macKey)
            return decryptString(data, encKey, macKey).toString(Charsets.UTF_8)
        } finally {
            encKey.fill(0)
            macKey.fill(0)
        }
    }

    private fun deriveKey(
        header: BitwardenHeader,
        password: CharArray,
        salt: ByteArray,
    ): ByteArray =
        when (header.kdfType) {
            PBKDF2 -> {
                val iterations = header.kdfIterations
                require(iterations in 1..MAX_PBKDF2_ITERATIONS) { "Unsupported key derivation settings" }
                val passwordBytes = PBEParametersGenerator.PKCS5PasswordToUTF8Bytes(password)
                try {
                    val generator = PKCS5S2ParametersGenerator(SHA256Digest()).apply { init(passwordBytes, salt, iterations) }
                    (generator.generateDerivedMacParameters(KEY_BITS) as KeyParameter).key
                } finally {
                    passwordBytes.fill(0)
                }
            }
            ARGON2ID -> {
                val iterations = header.kdfIterations
                val memoryMib = header.kdfMemory ?: 0
                val parallelism = header.kdfParallelism ?: 0
                require(
                    iterations in 1..MAX_ARGON2_ITERATIONS &&
                        memoryMib in 1..MAX_ARGON2_MEMORY_MIB &&
                        parallelism in 1..MAX_ARGON2_PARALLELISM,
                ) { "Unsupported key derivation settings" }
                // Bitwarden hashes the salt for Argon2id, which wants one of a fixed size.
                val saltHash = MessageDigest.getInstance("SHA-256").digest(salt)
                Argon2id.derive(password, saltHash, memoryMib * KIB_PER_MIB, iterations, parallelism, KEY_BITS / Byte.SIZE_BITS)
            }
            else -> throw IllegalArgumentException("Unsupported key derivation settings")
        }

    /** HKDF-Expand (RFC 5869) to one SHA-256 block: all a 32-byte key needs. */
    private fun hkdfExpand(
        key: ByteArray,
        info: String,
    ): ByteArray =
        Mac.getInstance(HMAC).run {
            init(SecretKeySpec(key, HMAC))
            update(info.toByteArray(Charsets.UTF_8))
            update(1)
            doFinal()
        }

    private fun decryptString(
        encString: String,
        encKey: ByteArray,
        macKey: ByteArray,
    ): ByteArray {
        val type = encString.substringBefore('.', "")
        require(type == AES_CBC_HMAC) { "Unsupported encryption in the export" }
        val parts = encString.substringAfter('.').split('|')
        require(parts.size == 3) { "Damaged export" }
        val (iv, ciphertext, mac) =
            try {
                parts.map { Base64.decode(it) }
            } catch (e: Exception) {
                throw IllegalArgumentException("Damaged export", e)
            }
        val expected =
            Mac.getInstance(HMAC).run {
                init(SecretKeySpec(macKey, HMAC))
                update(iv)
                doFinal(ciphertext)
            }
        if (!MessageDigest.isEqual(expected, mac)) throw BadPaddingException("Wrong file password")
        return Cipher.getInstance(AES_CBC).run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(encKey, "AES"), IvParameterSpec(iv))
            doFinal(ciphertext)
        }
    }

    private const val PBKDF2 = 0
    private const val ARGON2ID = 1
    private const val AES_CBC_HMAC = "2"
    private const val HMAC = "HmacSHA256"
    private const val AES_CBC = "AES/CBC/PKCS5Padding"
    private const val KEY_BITS = 256
    private const val KIB_PER_MIB = 1024

    // Bounds for settings read from the file, so a crafted one cannot make the import spin for
    // minutes or take more memory than a phone has. Bitwarden's own defaults sit well inside them.
    private const val MAX_PBKDF2_ITERATIONS = 2_000_000
    private const val MAX_ARGON2_ITERATIONS = 10
    private const val MAX_ARGON2_MEMORY_MIB = 256
    private const val MAX_ARGON2_PARALLELISM = 16
}
