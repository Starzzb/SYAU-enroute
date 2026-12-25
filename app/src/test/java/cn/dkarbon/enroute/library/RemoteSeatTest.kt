package cn.dkarbon.enroute.library

import cn.dkarbon.enroute.data.CredentialStore
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteSeatTest {
    private val pair: KeyPair by lazy {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(3072, SecureRandom())
        generator.generateKeyPair()
    }

    private val dummySession = LibrarySession("portal-token-must-not-leak", 2024123456L, "同学", "test")
    private val dummyPlan = RemoteSeatPlan(
        roomId = 100489476L,
        date = "20261223",
        beginTime = "2026-12-23 14:00:00",
        endTime = "2026-12-23 16:00:00",
        runAt = 1_800_000_000_000L,
        candidateDevIds = listOf(100489511L, 100489512L),
        testName = "",
        memo = "",
    )

    private fun serverOpen(action: String, envelope: String): Pair<JsonObject, ByteArray> {
        val env = Json.parseToJsonElement(envelope).jsonObject
        assertEquals(1, env["v"]!!.jsonPrimitive.content.toInt())
        assertEquals(RemoteSeatCrypto.KID, env["kid"]!!.jsonPrimitive.content)
        val nonce = env["n"]!!.jsonPrimitive.content
        assertTrue(nonce.matches(Regex("[0-9a-f]{32}")))
        val rsa = Cipher.getInstance("RSA/ECB/OAEPPadding")
        rsa.init(Cipher.DECRYPT_MODE, pair.private, OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT))
        val cek = rsa.doFinal(Base64.getDecoder().decode(env["ek"]!!.jsonPrimitive.content))
        assertEquals(32, cek.size)
        val aes = Cipher.getInstance("AES/GCM/NoPadding")
        aes.init(Cipher.DECRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, Base64.getDecoder().decode(env["iv"]!!.jsonPrimitive.content)))
        aes.updateAAD("enroute-seat-v1:request:$action:$nonce".toByteArray(StandardCharsets.UTF_8))
        val plain = String(aes.doFinal(Base64.getDecoder().decode(env["ct"]!!.jsonPrimitive.content)), StandardCharsets.UTF_8)
        return Json.parseToJsonElement(plain).jsonObject to cek
    }

    private fun serverSeal(action: String, nonce: String, cek: ByteArray, body: JsonObject): String {
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val aes = Cipher.getInstance("AES/GCM/NoPadding")
        aes.init(Cipher.ENCRYPT_MODE, SecretKeySpec(RemoteSeatCrypto.responseKey(cek), "AES"), GCMParameterSpec(128, iv))
        aes.updateAAD("enroute-seat-v1:response:$action:$nonce".toByteArray(StandardCharsets.UTF_8))
        val ct = aes.doFinal(body.toString().toByteArray(StandardCharsets.UTF_8))
        return buildJsonObject {
            put("v", 1)
            put("kid", RemoteSeatCrypto.KID)
            put("iv", Base64.getEncoder().encodeToString(iv))
            put("ct", Base64.getEncoder().encodeToString(ct))
        }.toString()
    }

    private fun nonceOf(envelope: String) = Json.parseToJsonElement(envelope).jsonObject["n"]!!.jsonPrimitive.content

    @Test
    fun pinnedKeyIsRsa3072AndValidSpki() {
        val key = RemoteSeatCrypto.publicKey() as java.security.interfaces.RSAPublicKey
        assertEquals(3072, key.modulus.bitLength())
        assertEquals(65537L, key.publicExponent.toLong())
        val der = Base64.getDecoder().decode(RemoteSeatCrypto.PINNED_SPKI_BASE64)
        assertTrue(der.copyOfRange(0, 4).contentEquals(byteArrayOf(0x30, 0x82.toByte(), 0x01, 0xa2.toByte())))
    }

    @Test
    fun createEncryptsTokenAndPlanAndReturnsTicket() {
        var capturedRaw = ""
        val client = RemoteSeatClient("https://example.invalid/api/seat/v1", pair.public, { 1_800_000_000_123L }) { url, raw ->
            assertEquals("https://example.invalid/api/seat/v1/create", url)
            assertEquals(raw, raw.trim())
            capturedRaw = raw
            val (body, cek) = serverOpen("create", raw)
            assertEquals("portal-token-must-not-leak", body["token"]!!.jsonPrimitive.content)
            assertEquals(2024123456L, body["accNo"]!!.jsonPrimitive.longOrNull)
            assertEquals(1_800_000_000_123L, body["ts"]!!.jsonPrimitive.longOrNull)
            assertEquals("client-owned-id", body["jobId"]!!.jsonPrimitive.content)
            assertEquals("client-owned-secret", body["jobSecret"]!!.jsonPrimitive.content)
            // No separate authorization means no password/credential field in the request.
            assertNull(body["relogin"])
            val plan = body["plan"]!!.jsonObject
            assertEquals(100489476L, plan["roomId"]!!.jsonPrimitive.longOrNull)
            assertEquals("20261223", plan["date"]!!.jsonPrimitive.content)
            assertEquals("2026-12-23 14:00:00", plan["beginTime"]!!.jsonPrimitive.content)
            assertEquals(listOf(100489511L, 100489512L), plan["candidateDevIds"]!!.jsonArray.map { it.jsonPrimitive.longOrNull!! })
            serverSeal("create", nonceOf(raw), cek, buildJsonObject {
                put("ok", true)
                put("job", buildJsonObject { put("id", "client-owned-id"); put("state", "scheduled"); put("runAt", 1_800_000_000_000L) })
            })
        }
        val proposed = RemoteSeatTicket("client-owned-id", "client-owned-secret", 1_800_000_000_000L, 100489476L, "20261223", "2026-12-23 14:00:00", "2026-12-23 16:00:00")
        val ticket = client.create(dummySession, dummyPlan, proposed)
        assertEquals("client-owned-id", ticket.jobId)
        assertEquals("client-owned-secret", ticket.secret)
        assertEquals(100489476L, ticket.roomId)
        assertFalse(capturedRaw.contains("portal-token-must-not-leak"))
        assertFalse(capturedRaw.contains("20261223"))
        assertFalse(capturedRaw.contains("client-owned-secret"))
        assertFalse(ticket.toString().contains("client-owned-secret"))
    }

    @Test
    fun statusAndCancelUseEncryptedJobSecretAndSanitizeDisplay() {
        val ticket = RemoteSeatTicket("job-9", "credential-secret", 1_800_000_000_000L, 7L, "20261223", "a", "b")
        val seen = mutableListOf<String>()
        val client = RemoteSeatClient("https://example.invalid/api/seat/v1", pair.public, { 123L }) { url, raw ->
            val action = url.substringAfterLast('/')
            seen.add(action)
            val (body, cek) = serverOpen(action, raw)
            assertEquals("job-9", body["jobId"]!!.jsonPrimitive.content)
            assertEquals("credential-secret", body["jobSecret"]!!.jsonPrimitive.content)
            assertFalse(raw.contains("credential-secret"))
            serverSeal(action, nonceOf(raw), cek, buildJsonObject {
                put("ok", true)
                put("job", buildJsonObject {
                    put("id", "job-9"); put("state", if (action == "cancel") "canceled" else "retrying")
                    put("runAt", 1_800_000_000_000L); put("updatedAt", 456L); put("total", 2); put("currentIndex", 0)
                    put("message", "验证码被拒，正在换图"); put("token", "server-should-not-return-this")
                    put("attempts", buildJsonArray {
                        add(buildJsonObject { put("seatId", 100489511L); put("stage", "submit"); put("outcome", "rejected") })
                        add(buildJsonObject { put("seatId", 100489512L); put("stage", "submit"); put("outcome", "captcha_tried") })
                    })
                })
            })
        }
        val status = client.status(ticket)
        assertEquals(RemoteSeatState.Retrying, status.state)
        assertEquals("验证码被拒，正在换图", status.message)
        assertEquals(2, status.attempts.size)
        assertEquals("座位 #100489511 · 验证码未通过", status.attempts[0].summary)
        // Old server responses have no "steps" field: the list defaults to empty.
        assertTrue(status.steps.isEmpty())
        val canceled = client.cancel(ticket)
        assertEquals(RemoteSeatState.Canceled, canceled.state)
        assertTrue(canceled.state.terminal)
        assertEquals(listOf("status", "cancel"), seen)
    }

    @Test
    fun businessErrorIsLocalizedWithoutReturningServerMessageOrSecret() {
        val client = RemoteSeatClient("https://example.invalid/api/seat/v1", pair.public, { 123L }) { _, raw ->
            val (_, cek) = serverOpen("status", raw)
            serverSeal("status", nonceOf(raw), cek, buildJsonObject {
                put("ok", false); put("error", "not_found")
                put("detail", "secret internals token=do-not-display")
            })
        }
        val error = runCatching { client.status(RemoteSeatTicket("missing", "x", 1L, 1L, "d", "b", "e")) }.exceptionOrNull()
        assertTrue(error is RemoteSeatException)
        assertEquals("not_found", (error as RemoteSeatException).error)
        assertEquals("托管任务不存在，可能已完成清理或凭据无效", error.message)
        assertFalse(error.message!!.contains("do-not-display"))
    }

    @Test
    fun tamperedOrMisdirectedResponseIsRejected() {
        val (envelope, cek) = RemoteSeatCrypto.seal("status", buildJsonObject { put("x", 1) }, pair.public, 123L)
        val nonce = nonceOf(envelope)
        val valid = serverSeal("status", nonce, cek, buildJsonObject { put("ok", true) })
        assertEquals(true, RemoteSeatCrypto.openResponse("status", nonce, cek, valid)["ok"]!!.jsonPrimitive.content.toBoolean())
        assertTrue(runCatching { RemoteSeatCrypto.openResponse("cancel", nonce, cek, valid) }.isFailure)
        // Flip one base64 character in the ciphertext.
        val obj = Json.parseToJsonElement(valid).jsonObject
        val ct = obj["ct"]!!.jsonPrimitive.content
        val changed = ct.substring(0, 4) + (if (ct[4] == 'A') 'B' else 'A') + ct.substring(5)
        val tampered = JsonObject(obj + ("ct" to JsonPrimitive(changed)))
        assertTrue(runCatching { RemoteSeatCrypto.openResponse("status", nonce, cek, tampered.toString()) }.isFailure)
        val wrongKid = JsonObject(obj + ("kid" to JsonPrimitive("other")))
        assertTrue(runCatching { RemoteSeatCrypto.openResponse("status", nonce, cek, wrongKid.toString()) }.isFailure)
    }

    @Test
    fun requestNonceAndCiphertextAreFreshAndActionBound() {
        val body = buildJsonObject { put("token", "t") }
        val a = RemoteSeatCrypto.seal("create", body, pair.public, 123L)
        val b = RemoteSeatCrypto.seal("create", body, pair.public, 123L)
        assertNotEquals(a.first, b.first)
        assertNotEquals(nonceOf(a.first), nonceOf(b.first))
        assertFalse(a.first.contains("\"t\""))
        val action = runCatching { RemoteSeatCrypto.seal("bogus", body, pair.public, 123L) }
        assertTrue(action.isFailure)
        val (_, cek) = serverOpen("create", a.first)
        // An encrypted response is bound to the receiving request's nonce and action.
        val response = serverSeal("create", nonceOf(b.first), cek, buildJsonObject { put("ok", true) })
        assertTrue(runCatching { RemoteSeatCrypto.openResponse("create", nonceOf(a.first), cek, response) }.isFailure)
    }

    @Test
    fun pendingTicketCodecRoundTripsAndRejectsMissingFields() {
        val ticket = RemoteSeatTicket("job id", "s", 12L, 8L, "20261223", "2026-12-23 14:00:00", "2026-12-23 16:00:00")
        assertEquals(ticket, RemoteSeatTicketCodec.decode(RemoteSeatTicketCodec.encode(ticket)))
        assertNull(RemoteSeatTicketCodec.decode("not-json"))
        assertNull(RemoteSeatTicketCodec.decode("{\"jobId\":\"only\"}"))
        assertNull(RemoteSeatTicketCodec.decode("{\"jobId\":\"id\",\"secret\":\"\",\"runAt\":1,\"roomId\":1,\"date\":\"d\",\"beginTime\":\"b\",\"endTime\":\"e\"}"))
        val encoded = RemoteSeatTicketCodec.encode(ticket)
        assertTrue(encoded.contains("\"secret\":\"s\""))
        assertFalse(ticket.toString().contains("job id"))
    }

    @Test
    fun expiredOrIncompleteLocalSessionNeverLeavesTheDevice() {
        var called = false
        val client = RemoteSeatClient("https://example.invalid/api/seat/v1", pair.public, { 1L }) { _, _ -> called = true; "" }
        assertEquals("session_required", runCatching { client.create(dummySession.copy(expired = true), dummyPlan) }.exceptionOrNull().let { (it as? RemoteSeatException)?.error })
        assertEquals("session_required", runCatching { client.create(dummySession.copy(accNo = null), dummyPlan) }.exceptionOrNull().let { (it as? RemoteSeatException)?.error })
        assertFalse(called)
        assertEquals("session_required", runCatching { client.create(dummySession.copy(token = " "), dummyPlan) }.exceptionOrNull().let { (it as? RemoteSeatException)?.error })
        assertFalse(called)
    }

    @Test
    fun reloginCredentialsRequireSeparateAuthorizationAndAreEncryptedBeforeLeaving() {
        var capturedRaw = ""
        val client = RemoteSeatClient("https://example.invalid/api/seat/v1", pair.public, { 1_800_000_000_123L }) { _, raw ->
            capturedRaw = raw
            val (body, cek) = serverOpen("create", raw)
            val relogin = body["relogin"]!!.jsonObject
            assertEquals(setOf("enabled", "username", "password"), relogin.keys)
            assertTrue(relogin["enabled"]!!.jsonPrimitive.content.toBoolean())
            assertEquals("2024000001", relogin["username"]!!.jsonPrimitive.content)
            assertEquals("local-only-password-测试", relogin["password"]!!.jsonPrimitive.content)
            assertEquals("portal-token-must-not-leak", body["token"]!!.jsonPrimitive.content)
            assertNull(body["plan"]!!.jsonObject["relogin"])
            assertNull(body["plan"]!!.jsonObject["password"])
            serverSeal("create", nonceOf(raw), cek, buildJsonObject {
                put("ok", true)
                put("job", buildJsonObject { put("id", "job-relogin"); put("state", "scheduled"); put("runAt", 1_800_000_000_000L) })
            })
        }
        val credentials = CredentialStore.Credentials("2024000001", "local-only-password-测试")
        val ticket = RemoteSeatTicket("job-relogin", "secret-relogin", 1_800_000_000_000L, 100489476L, "20261223", "2026-12-23 14:00:00", "2026-12-23 16:00:00")
        client.create(dummySession, dummyPlan, ticket, credentials)
        assertFalse(capturedRaw.contains("2024000001"))
        assertFalse(capturedRaw.contains("local-only-password"))
        assertFalse(capturedRaw.contains("portal-token-must-not-leak"))
        assertFalse(ticket.toString().contains("secret-relogin"))
        assertFalse(ticket.toString().contains("local-only-password"))
        assertFalse(credentials.toString().contains("2024000001"))
        assertFalse(credentials.toString().contains("local-only-password"))
    }

    @Test
    fun incompleteReloginCredentialsAreRejectedLocallyBeforeEncryptionOrNetwork() {
        var called = false
        val client = RemoteSeatClient("https://example.invalid/api/seat/v1", pair.public, { 1L }) { _, _ -> called = true; "" }
        val error = runCatching {
            client.create(dummySession, dummyPlan, RemoteSeatClient.newTicket(dummyPlan), CredentialStore.Credentials("2024000001", ""))
        }.exceptionOrNull() as? RemoteSeatException
        assertEquals("relogin_invalid", error?.error)
        assertFalse(called)
    }

    @Test
    fun newTicketUsesUuidAndUrlSafeSecretAndUnknownResultLeavesRecoverableCredential() {
        val first = RemoteSeatClient.newTicket(dummyPlan)
        val second = RemoteSeatClient.newTicket(dummyPlan)
        assertTrue(first.jobId.matches(Regex("[0-9a-f-]{36}")))
        assertTrue(first.secret.matches(Regex("[A-Za-z0-9_-]{43}")))
        assertNotEquals(first.secret, second.secret)
        assertNotEquals(first.jobId, second.jobId)
        val client = RemoteSeatClient("https://example.invalid/api/seat/v1", pair.public, { 123L }) { _, _ ->
            throw java.net.SocketTimeoutException("simulated lost create response")
        }
        val error = runCatching { client.create(dummySession, dummyPlan, first) }.exceptionOrNull()
        assertTrue(error is RemoteSeatException)
        assertEquals("network", (error as RemoteSeatException).error)
        // The caller already owns `first`; it can still be sealed locally and used to query/cancel.
        assertEquals(first, RemoteSeatTicketCodec.decode(RemoteSeatTicketCodec.encode(first)))
    }

    @Test
    fun statusParsesOrderedStepsAndDropsDirtyEntries() {
        val ticket = RemoteSeatTicket("job-steps", "credential-secret", 1_800_000_000_000L, 7L, "20261223", "a", "b")
        val client = RemoteSeatClient("https://example.invalid/api/seat/v1", pair.public, { 123L }) { _, raw ->
            val (_, cek) = serverOpen("status", raw)
            serverSeal("status", nonceOf(raw), cek, buildJsonObject {
                put("ok", true)
                put("job", buildJsonObject {
                    put("id", "job-steps")
                    put("state", "success")
                    put("runAt", 1_800_000_000_000L)
                    put("message", "预约成功")
                    put("steps", buildJsonArray {
                        add(buildJsonObject {
                            put("seq", 1)
                            put("step", "plan")
                            put("status", "ok")
                            put("at", 1_800_000_000_001L)
                            put("detail", "scheduled")
                        })
                        add(buildJsonObject {
                            put("seq", 2)
                            put("step", "rule")
                            put("status", "skipped")
                            put("seatId", 100489511L)
                            put("at", 1_800_000_000_002L)
                            put("detail", "only_view")
                        })
                        add(JsonPrimitive("dirty-not-an-object"))
                        add(buildJsonObject { put("step", "evil"); put("status", "ok") })
                        add(buildJsonObject { put("step", "submit"); put("status", "done") })
                        add(buildJsonObject {
                            put("step", "captcha")
                            put("status", "failed")
                            put("seatId", -5L)
                            put("at", "soon")
                            put("detail", "portal raw text 学号")
                        })
                        add(buildJsonObject {
                            put("step", "submit")
                            put("status", "ok")
                            put("seatId", 100489512L)
                            put("at", 1_800_000_000_009L)
                            put("detail", "ACCEPTED")
                            put("raw", "ignored server extra")
                        })
                        add(buildJsonObject {
                            put("step", "submit")
                            put("status", "uncertain")
                            put("seatId", 100489511L)
                            put("at", 1_800_000_000_008L)
                            put("detail", "network_uncertain")
                        })
                        add(buildJsonObject { put("step", 123); put("status", "ok") })
                        add(buildJsonObject {
                            put("step", "tips")
                            put("status", "ok")
                            put("seatId", true)
                            put("at", 1_800_000_000_010L)
                            put("detail", "x".repeat(40))
                        })
                    })
                })
            })
        }
        val job = client.status(ticket)
        assertEquals(RemoteSeatState.Success, job.state)
        assertEquals(
            listOf(
                RemoteSeatStep("plan", "ok", at = 1_800_000_000_001L, detail = "scheduled"),
                RemoteSeatStep("rule", "skipped", 100489511L, 1_800_000_000_002L, "only_view"),
                RemoteSeatStep("captcha", "failed"),
                RemoteSeatStep("submit", "ok", 100489512L, 1_800_000_000_009L, "accepted"),
                RemoteSeatStep("submit", "uncertain", 100489511L, 1_800_000_000_008L, "network_uncertain"),
                RemoteSeatStep("tips", "ok", at = 1_800_000_000_010L),
            ),
            job.steps,
        )
        assertTrue(job.steps[0].succeeded)
        assertTrue(job.steps[1].settled)
        assertTrue(job.steps[2].settled)
        assertTrue(job.steps[4].settled)
        assertFalse(RemoteSeatStep("wait", "pending").settled)
        assertFalse(RemoteSeatStep("captcha", "running").settled)
    }

    @Test
    fun missingOrNonArrayStepsFallBackToEmptyAndLegacyAttemptsStillParse() {
        val ticket = RemoteSeatTicket("job-legacy", "credential-secret", 1_800_000_000_000L, 7L, "20261223", "a", "b")
        val variants: List<JsonElement?> = listOf(
            null,
            JsonPrimitive("not-an-array"),
            JsonPrimitive(3),
            buildJsonObject { put("step", "plan"); put("status", "ok") },
        )
        for (stepsValue in variants) {
            val client = RemoteSeatClient("https://example.invalid/api/seat/v1", pair.public, { 123L }) { _, raw ->
                val (_, cek) = serverOpen("status", raw)
                serverSeal("status", nonceOf(raw), cek, buildJsonObject {
                    put("ok", true)
                    put("job", buildJsonObject {
                        put("id", "job-legacy")
                        put("state", "retrying")
                        put("runAt", 1_800_000_000_000L)
                        put("updatedAt", 456L)
                        put("message", "验证码被拒，正在换图")
                        if (stepsValue != null) put("steps", stepsValue)
                        put("attempts", buildJsonArray {
                            add(buildJsonObject { put("seatId", 100489511L); put("stage", "submit"); put("outcome", "rejected") })
                        })
                    })
                })
            }
            val job = client.status(ticket)
            assertEquals(RemoteSeatState.Retrying, job.state)
            assertTrue(job.steps.isEmpty())
            assertEquals(1, job.attempts.size)
            assertEquals("座位 #100489511 · 验证码未通过", job.attempts[0].summary)
        }
    }

    @Test
    fun stepsAreBoundedAndJobDefaultsToEmptySteps() {
        val legacy = RemoteSeatJob(id = "job-legacy", state = RemoteSeatState.Scheduled, runAt = 1L)
        assertTrue(legacy.steps.isEmpty())
        assertEquals(emptyList<RemoteSeatStep>(), legacy.copy().steps)
        val ticket = RemoteSeatTicket("job-many-steps", "credential-secret", 1_800_000_000_000L, 7L, "20261223", "a", "b")
        val client = RemoteSeatClient("https://example.invalid/api/seat/v1", pair.public, { 123L }) { _, raw ->
            val (_, cek) = serverOpen("status", raw)
            serverSeal("status", nonceOf(raw), cek, buildJsonObject {
                put("ok", true)
                put("job", buildJsonObject {
                    put("id", "job-many-steps")
                    put("state", "running")
                    put("runAt", 1_800_000_000_000L)
                    put("steps", buildJsonArray {
                        repeat(250) { index ->
                            add(buildJsonObject {
                                put("seq", index + 1)
                                put("step", "tips")
                                put("status", "pending")
                            })
                        }
                    })
                })
            })
        }
        val job = client.status(ticket)
        assertEquals(192, job.steps.size)
        assertTrue(job.steps.all { it.step == "tips" && it.status == "pending" })
    }
}
