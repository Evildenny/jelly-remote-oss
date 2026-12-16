package dev.jellyremote.data.auth

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypts the server access token with a key held in the Android Keystore, so the token isn't
 * readable from the app's files. The key never leaves the Keystore.
 *
 * Stored form: "k1:" + Base64(IV + ciphertext), AES-256-GCM. If the Keystore fails (rare, on buggy
 * devices) the token is kept as "p1:" + token rather than signing the user out on every launch.
 */
@Singleton
class TokenCipher @Inject constructor() {

    fun encrypt(token: String): String {
        if (keystoreUnavailable) return PLAIN + token
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
            val sealed = cipher.iv + cipher.doFinal(token.encodeToByteArray())
            KEYSTORE + Base64.encodeToString(sealed, Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.w(TAG, "Keystore encryption failed; storing the token unencrypted", e)
            PLAIN + token
        }
    }

    /** The token, or null if it can't be recovered (the key is gone, e.g. after a device restore). */
    fun decrypt(stored: String): String? = when {
        stored.startsWith(PLAIN) -> stored.removePrefix(PLAIN)
        stored.startsWith(KEYSTORE) -> try {
            val sealed = Base64.decode(stored.removePrefix(KEYSTORE), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
            cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES).decodeToString()
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't decrypt the saved token; signing in again is needed", e)
            null
        }
        else -> null
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val TAG = "TokenCipher"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "jelly_remote_access_token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val KEYSTORE = "k1:"
        const val PLAIN = "p1:"

        /** Robolectric has no Android Keystore. */
        val keystoreUnavailable: Boolean = Build.FINGERPRINT == "robolectric"
    }
}
