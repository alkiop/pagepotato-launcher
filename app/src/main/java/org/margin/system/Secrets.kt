@file:Suppress("NewApi")

package org.margin.system

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Small secrets in app-private preferences, encrypted with a key that never leaves the Android Keystore. */
object Secrets {
    private const val PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "margin-secrets"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun get(context: Context, name: String): String? {
        val blob = Base64.decode(prefs(context).getString(name, null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        try {
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, blob, 0, IV_BYTES))
            return String(cipher.doFinal(blob, IV_BYTES, blob.size - IV_BYTES), Charsets.UTF_8)
        } catch (e: GeneralSecurityException) {
            throw Failure("The saved sign-in can't be read any more. Please sign in again.")
        }
    }

    fun set(context: Context, name: String, value: String): Boolean {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val blob = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val saved = prefs(context).edit().putString(name, Base64.encodeToString(blob, Base64.NO_WRAP)).commit()
        if (!saved) throw Failure("The sign-in could not be saved. Is the storage full?")
        return true
    }

    fun delete(context: Context, name: String): Boolean {
        if (!prefs(context).edit().remove(name).commit()) throw Failure("The saved sign-in could not be removed.")
        return true
    }

    private fun prefs(context: Context) = context.getSharedPreferences("margin_secrets", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply {
            init(KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }.generateKey()
    }
}
