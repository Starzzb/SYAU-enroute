package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.map.MapDataset
import cn.dkarbon.enroute.data.map.MapIdentityCrypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyPairGenerator
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

@RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [28])
class MapIdentityEnvelopeTest {

    private fun serverOpen(envJson: String, kp: java.security.KeyPair, expectedPurpose: String): Pair<String, String> {
        val o = kotlinx.serialization.json.Json.parseToJsonElement(envJson) as kotlinx.serialization.json.JsonObject
        fun s(k: String) = (o[k] as kotlinx.serialization.json.JsonPrimitive).content
        require(s("p") == expectedPurpose)
        val rsa = Cipher.getInstance("RSA/ECB/OAEPPadding")
        rsa.init(
            Cipher.DECRYPT_MODE, kp.private,
            OAEPParameterSpec("SHA-256", "MGF1", java.security.spec.MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT),
        )
        val cek = rsa.doFinal(Base64.getDecoder().decode(s("ek")))
        val nonce = s("n")
        val aes = Cipher.getInstance("AES/GCM/NoPadding")
        aes.init(Cipher.DECRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, Base64.getDecoder().decode(s("iv"))))
        aes.updateAAD("enroute-map-v1:${s("p")}:$nonce".toByteArray(Charsets.UTF_8))
        val ct = aes.doFinal(Base64.getDecoder().decode(s("ct")))
        val inner = kotlinx.serialization.json.Json.parseToJsonElement(String(ct, Charsets.UTF_8)) as kotlinx.serialization.json.JsonObject
        val sid = (inner["sid"] as kotlinx.serialization.json.JsonPrimitive).content
        val uk = (inner["uk"] as kotlinx.serialization.json.JsonPrimitive).content
        return sid to uk
    }

    @Test
    fun `客户端 RSA 信封封的学号 服务端私钥能精确解开`() {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair()
        val sid = "2024000000"
        val uk = "test-user-key-32-bytes-random"
        val sealed = MapIdentityCrypto.seal(MapIdentityCrypto.PURPOSE_CONTRIBUTE, sid, uk, kp.public)
        // 密文信封表面绝不能出现学号明文
        assertFalse(sealed.contains(sid))
        val (gotSid, gotUk) = serverOpen(sealed, kp, MapIdentityCrypto.PURPOSE_CONTRIBUTE)
        assertEquals(sid, gotSid)
        assertEquals(uk, gotUk)

        // 用途不同的信封不能被混用（防重放到其它用途）
        var rejected = false
        try {
            serverOpen(sealed, kp, "map_profile")
        } catch (e: Exception) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun `fieldBy 贡献者代号能随数据集解析合并并持久化`() {
        val full = """
            {"schema":1,"mapVersion":"2026.12.24-1","rev":2,"fields":["楼层"],
             "features":{"f19":{"楼层":"3"}},"fieldBy":{"f19":{"楼层":"#a1b2c3d4e5"}},"fieldRev":{},"deleted":[]}
        """.trimIndent()
        val ds = MapDataset.parse(full)!!
        assertEquals("#a1b2c3d4e5", ds.fieldBy["f19"]?.get("楼层"))
        // encode → parse 往返不丢 fieldBy
        val back = MapDataset.parse(MapDataset.encode(ds))!!
        assertEquals("#a1b2c3d4e5", back.fieldBy["f19"]?.get("楼层"))

        // 增量合并也能带上新代号
        val inc = """
            {"schema":1,"mapVersion":"2026.12.24-1","rev":3,"incremental":true,"fields":["楼层"],
             "features":{"f19":{"楼层":"5"}},"fieldBy":{"f19":{"楼层":"#9988776655"}},"fieldRev":{},"deleted":[]}
        """.trimIndent()
        val merged = MapDataset.merge(ds, MapDataset.parse(inc)!!)
        assertEquals("5", merged.features["f19"]?.get("楼层"))
        assertEquals("#9988776655", merged.fieldBy["f19"]?.get("楼层"))
    }
}
