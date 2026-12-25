package cn.dkarbon.enroute.data.srun

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import cn.dkarbon.enroute.data.SessionCodec
import cn.dkarbon.enroute.data.SessionCrypto
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Encrypted jar for ONLY srun's two session cookies.
 *
 * Deliberately separate from URP CredentialStore in all three dimensions:
 * - SharedPreferences file `enroute_srun_session` (not unified identity prefs);
 * - AndroidKeyStore alias `enroute.srun.session.key.v1` (never the URP alias);
 * - AES-256-GCM AAD `cn.dkarbon.enroute.srun.session.v1`.
 *
 * It NEVER stores an account or password. A failure deletes only this scope's blob/key,
 * never the unified credential; wiping all app data must explicitly forget this store.
 */
class SrunSessionStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(): Map<String, String> {
        val blob = prefs.getString(KEY_BLOB, "")?.takeIf { it.isNotBlank() } ?: return emptyMap()
        if (!blob.startsWith(SessionCodec.PREFIX)) { clear(); return emptyMap() }
        return runCatching {
            val key = key(create = false) ?: error("srun session key missing")
            val plain = SessionCrypto.open(key, blob.removePrefix(SessionCodec.PREFIX), AAD)
                ?: error("srun session cannot decrypt")
            val out = LinkedHashMap<String, String>()
            String(plain, Charsets.UTF_8).lineSequence().filter { it.isNotEmpty() }.forEach { line ->
                val name = URLDecoder.decode(line.substringBefore('='), "UTF-8")
                val value = URLDecoder.decode(line.substringAfter('='), "UTF-8")
                if (name in KEEP && value.isNotEmpty()) out[name] = value
            }
            if (out.isEmpty()) error("srun session empty")
            out
        }.getOrElse { clear(); emptyMap() }
    }

    fun save(cookies: Map<String, String>): Boolean {
        val kept = cookies.filterKeys { it in KEEP && cookies[it].orEmpty().isNotEmpty() }
        if (kept.isEmpty()) return false
        return runCatching {
            val secret = key(create = true) ?: return false
            val plain = kept.entries.joinToString("\n") { (name, value) ->
                URLEncoder.encode(name, "UTF-8") + "=" + URLEncoder.encode(value, "UTF-8")
            }
            val sealed = SessionCrypto.seal(secret, plain.toByteArray(Charsets.UTF_8), AAD)
            prefs.edit().putString(KEY_BLOB, SessionCodec.PREFIX + sealed).commit()
        }.getOrDefault(false)
    }

    fun clear(): Boolean = runCatching {
        prefs.edit().remove(KEY_BLOB).commit()
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS)
        true
    }.getOrDefault(false)

    private fun key(create: Boolean): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        val existing = (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) existing else if (create) KeyGenerator.getInstance("AES", PROVIDER).apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
        }.generateKey() else null
    }.getOrNull()

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "enroute.srun.session.key.v1"
        const val AAD = "cn.dkarbon.enroute.srun.session.v1"
        const val PREFS = "enroute_srun_session"
        const val KEY_BLOB = "srun_session_sealed"
        val KEEP = setOf("PHPSESSID_8800", "_csrf-8800")
    }
}
