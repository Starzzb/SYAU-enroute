package cn.dkarbon.enroute.library

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import cn.dkarbon.enroute.data.SessionCrypto
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * On-device sealed copy of the one scheduler task ticket. The secret can query or cancel a job,
 * so it is encrypted with a library-specific AndroidKeyStore key and never written as plaintext.
 */
class RemoteSeatJobStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun load(): RemoteSeatTicket? {
        val sealed = prefs.getString(KEY_SEALED, null) ?: return null
        return try {
            val key = existingKey() ?: return null
            val plain = SessionCrypto.open(key, sealed, AAD) ?: return null
            RemoteSeatTicketCodec.decode(String(plain, Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun save(ticket: RemoteSeatTicket): Boolean {
        val payload = RemoteSeatTicketCodec.encode(ticket).toByteArray(Charsets.UTF_8)
        val sealed = try {
            SessionCrypto.seal(getOrCreateKey(), payload, AAD)
        } catch (_: Exception) {
            try {
                resetKey()
                SessionCrypto.seal(getOrCreateKey(), payload, AAD)
            } catch (_: Exception) {
                return false
            }
        }
        return prefs.edit().putString(KEY_SEALED, sealed).commit()
    }

    @Synchronized
    fun clear() {
        prefs.edit().remove(KEY_SEALED).commit()
    }

    private fun existingKey(): SecretKey? {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return store.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey {
        existingKey()?.let { return it }
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKey()
    }

    private fun resetKey() {
        try {
            val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS)
        } catch (_: Exception) {
            // A later getOrCreateKey() reports the save failure through false.
        }
        prefs.edit().remove(KEY_SEALED).commit()
    }

    companion object {
        internal const val PREFS_NAME = "enroute_library_remote_job"
        internal const val KEY_SEALED = "library_remote_ticket_sealed_v1"
        internal const val KEY_ALIAS = "enroute.library.remote.ticket.key.v1"
        internal const val AAD = "cn.dkarbon.enroute.library.remote.ticket.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
