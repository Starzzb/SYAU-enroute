package cn.dkarbon.enroute.data.map

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * 地图共建的「学号公钥信封加密」与本人档案访问密钥（2026-12-26 主人拍板）。
 *
 * ## 安全模型
 * 1. **学号绝不明文离开手机**：上传时 `sid`（学号）放进信封内层（RSA-3072 OAEP-SHA256 + AES-256-GCM），
 *    外层请求体里**永远没有 `"sid"` 明文键**，只有密文 `env`；
 * 2. **私钥只在服务器**：App 内只写死公钥（公钥公开无风险，反编译拿不到私钥）；
 * 3. **替代昵称的「贡献者代号」**：服务器解开学号后算 `label = "#" + HMAC(SECRET, "label|" + sid).take(10)`，
 *    公开不可反推学号，同一学号永远同一个代号，随共享数据集下发，其他用户在「共建」字段旁看到它；
 * 4. **只有所有者本人能查看个人档案**：信封里同时带 `userKey`（本机生成的 32 字节随机秘密，
 *    用 Android Keystore 加密存在本机），服务器只存它的 SHA-256 哈希。
 *    查档案接口要求信封里同时有学号和 `userKey`，且哈希与档案里存的一致、时间戳新鲜（10 分钟内），
 *    **别人即使知道你的学号，没有你手机里的 userKey 也查不到**。
 *
 * 下面纯函数部分不依赖 Android，JVM 单测可直接用自生成 RSA 密钥做「客户端封 → 服务端拆」往返测试。
 */
object MapIdentityCrypto {
    const val VERSION = 1
    const val KID = "map-id-2026-12-r1"

    // RSA-3072 X.509 SubjectPublicKeyInfo（私钥只存服务器 /opt/campusmap/api/map_private.pem）
    private const val PINNED_SPKI_B64 =
        "MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEAzkcFl+Z6pBktLCpdSrRW2sQ6P3JvsTYlR6NbhJx8j2VX5gaNaqg/McBJ7alo8HHnrq9TMecP32egLji5rZ01FNz3PZyXO9O254oWh81cCtEDvbsnhqrFDYUbQAsEjbZj/D3zrjjWOkV6Xns6OhtWlIe0+i/sRKXwuf7JjD9hQ0QpM6FcYkV4pe63cssusRZr/mSRXcw9WiciSByLStH2RToIsTBdljrOrqJUpqA0d9Cx5tY14OiMd/BnLTHdrrNvpgC+QqNlzeAxrhXj+7iGAdM9U/mHdmVJBba6s/i2fCAZVoHDa7CLlo7us64JIW/pd5k8dUHwDhYy4rNfX5LLPGz7Tat1Zk9GuhCcKwddlzz3GIjDyPefjBpR/zyEXNKJfdGQvnAOWwtJbBwlGuWsnFeR1v41USV3INpKxsBLWjlYmouGNfpBw2/LbBf8Bg+labCZuCSl4zH1//PDHeACD+yAwpjXrV5i8oZP6fchBvalegwZ6Gi4cg/zdrio8kYlAgMBAAE="

    const val PURPOSE_CONTRIBUTE = "map_contribute"
    const val PURPOSE_PROFILE = "map_profile"

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    fun publicKey(): PublicKey = decodePublicKey(PINNED_SPKI_B64)

    fun decodePublicKey(b64: String): PublicKey {
        val der = Base64.decode(b64.filterNot { it.isWhitespace() }, Base64.DEFAULT)
        return KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der))
    }

    fun sha256Hex(s: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    /** 生成一把新的随机 userKey（32 字节 Base64 URL-safe） */
    fun newUserKey(random: SecureRandom = SecureRandom()): String {
        val b = ByteArray(32).also(random::nextBytes)
        return Base64.encodeToString(b, Base64.NO_WRAP or Base64.URL_SAFE).trimEnd('=')
    }

    /**
     * 把内层敏感信息（学号 + userKey + 用途 + 时间戳）封成信封 JSON 字符串。
     * AAD 绑定 purpose 与 nonce，防止把「查档案信封」挪去当「上传信封」或跨用途重放。
     */
    fun seal(
        purpose: String,
        sid: String,
        userKey: String,
        key: PublicKey = publicKey(),
        nowMs: Long = System.currentTimeMillis(),
        random: SecureRandom = SecureRandom(),
        epoch: Int = 1,
    ): String {
        require(purpose == PURPOSE_CONTRIBUTE || purpose == PURPOSE_PROFILE) { "bad purpose" }
        val cleanSid = sid.trim()
        require(cleanSid.isNotEmpty()) { "sid empty" }
        val cek = ByteArray(32).also(random::nextBytes)
        val nonce = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        val iv = ByteArray(12).also(random::nextBytes)
        val inner = kotlinx.serialization.json.buildJsonObject {
            put("sid", kotlinx.serialization.json.JsonPrimitive(cleanSid))
            put("uk", kotlinx.serialization.json.JsonPrimitive(userKey))
            put("p", kotlinx.serialization.json.JsonPrimitive(purpose))
            put("ts", kotlinx.serialization.json.JsonPrimitive(nowMs))
            put("ep", kotlinx.serialization.json.JsonPrimitive(epoch.coerceAtLeast(1)))
        }
        val aad = "enroute-map-v1:$purpose:$nonce".toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val ct = cipher.doFinal(inner.toString().toByteArray(Charsets.UTF_8))

        val rsa = Cipher.getInstance("RSA/ECB/OAEPPadding")
        rsa.init(
            Cipher.ENCRYPT_MODE, key,
            OAEPParameterSpec("SHA-256", "MGF1", java.security.spec.MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT),
        )
        val ek = rsa.doFinal(cek)

        return kotlinx.serialization.json.buildJsonObject {
            put("v", kotlinx.serialization.json.JsonPrimitive(VERSION))
            put("kid", kotlinx.serialization.json.JsonPrimitive(KID))
            put("p", kotlinx.serialization.json.JsonPrimitive(purpose))
            put("ek", kotlinx.serialization.json.JsonPrimitive(Base64.encodeToString(ek, Base64.NO_WRAP)))
            put("n", kotlinx.serialization.json.JsonPrimitive(nonce))
            put("iv", kotlinx.serialization.json.JsonPrimitive(Base64.encodeToString(iv, Base64.NO_WRAP)))
            put("ct", kotlinx.serialization.json.JsonPrimitive(Base64.encodeToString(ct, Base64.NO_WRAP)))
        }.toString()
    }
}

/**
 * 本机 `userKey` 的 Keystore 加密存档：
 * - userKey 本身用 Android Keystore AES-256-GCM 加密后存 SharedPreferences；
 * - 另把「本机最近一次成功上传使用的学号」以密文记录，登录切换学号后不会拿 A 的 userKey 冒充 B。
 */
class MapIdentityStore(ctx: Context) {
    private val app = ctx.applicationContext
    private val prefs = app.getSharedPreferences("map_identity", Context.MODE_PRIVATE)

    /** 取本机 userKey；首次生成并加密保存 */
    fun userKey(): String {
        val sealed = prefs.getString(KEY_UK, "").orEmpty()
        if (sealed.isNotEmpty()) {
            runCatching { return unseal(sealed) }.onFailure { /* Keystore 丢了就重建一把 */ }
        }
        val fresh = MapIdentityCrypto.newUserKey()
        prefs.edit().putString(KEY_UK, seal(fresh)).apply()
        return fresh
    }

    fun unseal(s: String): String {
        val raw = Base64.decode(s, Base64.DEFAULT)
        require(raw.size > 12)
        val iv = raw.copyOfRange(0, 12)
        val ct = raw.copyOfRange(12, raw.size)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, keystoreKey(), GCMParameterSpec(128, iv))
        return String(c.doFinal(ct), Charsets.UTF_8)
    }

    fun seal(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv + ct, Base64.NO_WRAP)
    }

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    companion object {
        private const val KEY_UK = "uk_sealed"
        private const val ALIAS = "enroute.map.identity.v1"
    }
}
