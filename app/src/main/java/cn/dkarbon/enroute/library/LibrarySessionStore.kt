package cn.dkarbon.enroute.library

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import cn.dkarbon.enroute.data.SessionCrypto
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Pure payload codec, separated so corruption handling can be tested on the JVM without Android.
 * It contains only the fields explicitly allowed for the captured library session.
 */
internal object LibrarySessionCodec {
    fun encode(session: LibrarySession): String {
        val fields = LinkedHashMap<String, JsonValue>()
        fields["token"] = JsonString(session.token)
        fields["accNo"] = session.accNo?.let { JsonNumber(it.toString()) } ?: JsonNull
        fields["trueName"] = session.trueName?.let { JsonString(it) } ?: JsonNull
        fields["logonName"] = session.logonName?.let { JsonString(it) } ?: JsonNull
        fields["expired"] = JsonBool(session.expired)
        return LibraryJson.stringify(JsonObject(fields))
    }

    fun decode(payload: String): LibrarySession? {
        val obj = try {
            LibraryJson.parse(payload) as? JsonObject
        } catch (_: JsonParseFailure) {
            null
        } ?: return null
        val token = obj.stringOrNull("token")?.takeIf { it.isNotBlank() } ?: return null
        val accNoValue = obj["accNo"]
        val accNo = when (accNoValue) {
            null, JsonNull -> null
            is JsonNumber, is JsonString -> obj.longOrNull("accNo")?.takeIf { it > 0L } ?: return null
            else -> return null
        }
        val trueName = when (val value = obj["trueName"]) {
            null, JsonNull -> null
            is JsonString -> value.value.trim().takeIf { it.isNotEmpty() }
            else -> return null
        }
        val logonName = when (val value = obj["logonName"]) {
            null, JsonNull -> null
            is JsonString -> value.value.trim().takeIf { it.isNotEmpty() }
            else -> return null
        }
        val expired = obj.boolOrNull("expired") ?: false
        return LibrarySession(
            token = token,
            accNo = accNo,
            trueName = trueName,
            logonName = logonName,
            expired = expired,
        )
    }
}

/**
 * Local-only library login store.
 *
 * - Dedicated SharedPreferences file and dedicated AndroidKeyStore alias; never touches the URP
 *   session store or its alias.
 * - The payload is sealed with [SessionCrypto] (AES/GCM) and bound to a library-specific AAD.
 * - Only token/accNo/name/student-number/expired are stored here. Passwords live in the single
 *   unified [cn.dkarbon.enroute.data.CredentialStore], never in a second library copy.
 * - A missing key, changed key, tampered ciphertext or malformed payload is treated as logged out.
 * - On logout call [clear]; it clears local state only and performs no network request.
 */
class LibrarySessionStore(context: Context) : LibrarySessionPersistence {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Returns the restored session (including a stored expired marker), or null if unusable. */
    @Synchronized
    override fun load(): LibrarySession? {
        val sealed = prefs.getString(KEY_SEALED, null) ?: return null
        return try {
            val key = existingKey() ?: return null
            val plain = SessionCrypto.open(key, sealed, AAD) ?: return null
            LibrarySessionCodec.decode(String(plain, Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Saves the captured session locally. A blank token is rejected. If the Keystore key was
     * invalidated, it is reset once and a fresh key is generated for this new save.
     */
    @Synchronized
    override fun save(session: LibrarySession): Boolean {
        if (session.token.isBlank()) return false
        val payload = LibrarySessionCodec.encode(session).toByteArray(Charsets.UTF_8)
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

    /** Marks any locally stored session expired without contacting the portal. */
    @Synchronized
    override fun markExpired(): Boolean {
        val session = load() ?: return false
        if (session.expired) return true
        return save(session.copy(expired = true))
    }

    /** Clears local library credentials only. Safe to call repeatedly and while logged out. */
    @Synchronized
    override fun clear() {
        // Logout / full wipe is crypto-shredding: remove both the sealed token and its device key.
        resetKey()
    }

    /** True when some sealed value exists, even if it can no longer be decrypted. */
    fun hasStoredValue(): Boolean = prefs.contains(KEY_SEALED)

    private fun existingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey {
        existingKey()?.let { return it }
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(false)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun resetKey() {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
        } catch (_: Exception) {
            // A later getOrCreateKey() will surface a save failure as false.
        }
        prefs.edit().remove(KEY_SEALED).commit()
    }

    companion object {
        internal const val PREFS_NAME = "enroute_library_session"
        internal const val KEY_SEALED = "library_session_sealed_v1"
        internal const val KEY_ALIAS = "enroute.library.seat.session.key.v1"
        internal const val AAD = "cn.dkarbon.enroute.library.session.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
