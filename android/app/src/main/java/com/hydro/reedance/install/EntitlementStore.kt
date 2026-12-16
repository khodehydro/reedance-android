package com.hydro.reedance.install

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.hydro.reedance.BuildConfig
import com.hydro.reedance.domain.Entitlement
import com.hydro.reedance.domain.StoredEntitlement
import com.hydro.reedance.domain.Verify
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The server's entitlement keys (PREMIUM_ACCESS_ANDROID_FA.md §5.4): keyId → raw 32-byte Ed25519 public key.
 * Release trusts only production keys; the desktop's public TEST key `ent-test-1` only in DEMO/debug builds.
 * Never remove an old key unless it leaked: envelopes signed with it may still be active.
 */
internal object EntitlementKeys {
    /** Production keys. `ent-1` is added here once the server has made it (§11.4); until then no release envelope is trusted. */
    private val production: Map<String, String> = emptyMap()
    private const val TEST_KEY = "vZcwKZAedr9yZObU1w3cmbS7Wb95QBpcmsnWGedz0Xw"

    fun table(includeTest: Boolean = BuildConfig.DEMO_BUILD): Map<String, ByteArray> =
        (production + if(includeTest) mapOf("ent-test-1" to TEST_KEY) else emptyMap()).mapValues { Entitlement.b64(it.value)!! }

    /** BouncyCastle Ed25519 (Android has no Ed25519 in java.security before API 33). */
    fun verifier(keys: Map<String, ByteArray> = table()): Verify = { keyId, message, signature ->
        keys[keyId]?.let { raw ->
            runCatching {
                val signer = org.bouncycastle.crypto.signers.Ed25519Signer()
                signer.init(false, org.bouncycastle.crypto.params.Ed25519PublicKeyParameters(raw, 0))
                signer.update(message, 0, message.size)
                signer.verifySignature(signature)
            }.getOrDefault(false)
        }
    }
}

/**
 * `noBackupFilesDir/entitlement.bin` (§6.2): `iv (12) ‖ AES-256-GCM(StoredEntitlement JSON)` with a key that never
 * leaves the AndroidKeyStore, so an old backup cannot come back on this phone or another. Atomic writes. Anything that
 * does not open (key gone, damaged file) reads as no entitlement and the file is deleted.
 */
internal class EntitlementFileStore(context: Context) {
    private val dir = context.applicationContext.noBackupFilesDir
    private val file = File(dir, "entitlement.bin")

    @Synchronized fun read(): StoredEntitlement? {
        if(!file.isFile) return null
        val stored = runCatching { open(file.readBytes())?.let { Entitlement.storedOf(it.decodeToString()) } }.getOrNull()
        if(stored == null) file.delete()
        return stored
    }

    @Synchronized fun write(stored: StoredEntitlement) {
        val temp = File(dir, "entitlement.bin.tmp")
        java.io.FileOutputStream(temp).use { out -> out.write(seal(Entitlement.toJson(stored).toByteArray())); out.fd.sync() }
        check(temp.renameTo(file)) { "Could not save the subscription" }
    }

    /** Sign-out (§6.4): the envelope goes, packs and progress stay. */
    @Synchronized fun clear() { file.delete() }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setKeySize(256)
            .build())
        return generator.generateKey()
    }

    private fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain)
    }

    private fun open(sealed: ByteArray): ByteArray? = runCatching {
        require(sealed.size > 12 + 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12))
        cipher.doFinal(sealed, 12, sealed.size - 12)
    }.getOrNull()

    companion object {
        private const val ALIAS = "reedance_entitlement_v1"

        /**
         * This installation's id (§6.3): `d-` + a random UUID in `noBackupFilesDir/install_id`; never a hardware or system id, IMEI
         * or the advertising id. Clearing the data or reinstalling makes a new one (sign in and sync again).
         */
        @Synchronized fun installId(context: Context): String {
            val file = File(context.applicationContext.noBackupFilesDir, "install_id")
            file.takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.length in 8..128 && it.startsWith("d-") }?.let { return it }
            val id = "d-" + java.util.UUID.randomUUID().toString().replace("-", "")
            val temp = File(file.parentFile, "install_id.tmp")
            temp.writeText(id); check(temp.renameTo(file))
            return id
        }
    }
}
