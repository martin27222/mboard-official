// WHAT: Anbieter-Schlüssel verschlüsselt im privaten Ordner; der Hauptschlüssel liegt im Android-Schlüsselspeicher und verlässt ihn nie.
// WHY: eine kopierte Datei ist ohne dieses Gerät wertlos.  Verworfen: EncryptedSharedPreferences, weil von Google abgekündigt.
package io.github.martin27222.mboard.voice

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import io.github.martin27222.mboard.voice.core.Secrets
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class KeystoreSecrets(context: Context) : Secrets {
    private val folder = File(context.filesDir, "keys")

    @Synchronized
    override fun read(name: String): String? {
        val kept: ByteArray = try {
            AtomicFile(fileOf(name)).readFully()
        } catch (_: IOException) {
            return null
        }
        if (kept.size <= IV_BYTES) return null
        return try {
            val key: SecretKey = masterKey() ?: return null
            val cipher: Cipher = Cipher.getInstance(ALGORITHM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, kept, 0, IV_BYTES))
            cipher.updateAAD(name.toByteArray())
            String(cipher.doFinal(kept, IV_BYTES, kept.size - IV_BYTES), Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            null // Hauptschlüssel weg oder Datei verändert: gilt als fehlend, der Schlüssel wird neu getippt
        } catch (_: ProviderException) {
            null // so meldet Android einen gestörten Schlüsselspeicher; die Datei bleibt
        }
    }

    @Synchronized
    override fun write(name: String, value: String) {
        val cipher: Cipher = try {
            sealer(masterKey() ?: newMasterKey())
        } catch (_: GeneralSecurityException) {
            // Hauptschlüssel da, aber unbrauchbar (nach Systemupdates bekannt): was er schützte, ist ohnehin verloren.
            // WHY nicht bei ProviderException: die meldet auch vorübergehende Störungen, ein guter Hauptschlüssel ginge verloren
            KeyStore.getInstance(STORE).apply { load(null) }.deleteEntry(ALIAS)
            sealer(newMasterKey())
        }
        // WHY Name mitgesichert: eine vertauschte Datei gäbe den Schlüssel eines anderen Anbieters
        cipher.updateAAD(name.toByteArray())
        val sealed: ByteArray = cipher.doFinal(value.toByteArray())
        folder.mkdirs()
        val file = AtomicFile(fileOf(name))
        val out = file.startWrite()
        try {
            out.write(cipher.iv + sealed)
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw e
        }
    }

    @Synchronized
    override fun delete(name: String) = AtomicFile(fileOf(name)).delete()

    @Synchronized
    override fun clear() {
        if (!folder.deleteRecursively()) throw IOException("keys")
    }

    private fun sealer(key: SecretKey): Cipher = Cipher.getInstance(ALGORITHM).apply { init(Cipher.ENCRYPT_MODE, key) }

    private fun fileOf(name: String): File {
        require(NAME_FORM.matches(name)) { "name" }
        return File(folder, name)
    }

    private fun masterKey(): SecretKey? = KeyStore.getInstance(STORE).apply { load(null) }.getKey(ALIAS, null) as? SecretKey

    private fun newMasterKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
        init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build(),
        )
        generateKey()
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val ALIAS = "voice"
        const val ALGORITHM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val KEY_BITS = 256
        val NAME_FORM = Regex("[a-z0-9.-]{1,60}")
    }
}
