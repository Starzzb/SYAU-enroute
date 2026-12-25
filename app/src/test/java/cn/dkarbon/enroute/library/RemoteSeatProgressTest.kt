package cn.dkarbon.enroute.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteSeatProgressTest {

    @Test
    fun `null job and scheduled job never show fake success`() {
        val empty = RemoteSeatProgress.phases(null)
        assertEquals(6, empty.size)
        assertTrue(empty.all { it.state == "wait" })

        val scheduled = RemoteSeatJob("j1", RemoteSeatState.Scheduled, runAt = 1_800_000_000_000L)
        val sp = RemoteSeatProgress.phases(scheduled)
        assertTrue(sp.all { it.state == "wait" })
        assertEquals("计划已登记，等待到点执行", RemoteSeatProgress.headline(scheduled))
        assertTrue(RemoteSeatProgress.subline(scheduled).contains("尚未向门户提交"))
    }

    @Test
    fun `success only comes from portal accepted job state`() {
        val running = RemoteSeatJob(
            "j2", RemoteSeatState.Running, runAt = 1L,
            steps = listOf(
                RemoteSeatStep("session", "ok", detail = "verified"),
                RemoteSeatStep("seat_list", "ok", detail = "loaded"),
                RemoteSeatStep("submit", "running"),
            ),
        )
        val p = RemoteSeatProgress.phases(running)
        assertEquals("ok", p[0].state)
        assertEquals("ok", p[1].state)
        assertEquals("active", p[4].state)
        assertEquals("wait", p[5].state)
        assertFalse(p[5].state == "ok")

        val success = running.copy(state = RemoteSeatState.Success, steps = running.steps.dropLast(1) + RemoteSeatStep("submit", "ok", detail = "accepted"))
        val sp = RemoteSeatProgress.phases(success)
        assertEquals("ok", sp[4].state)
        assertEquals("ok", sp[5].state)
    }

    @Test
    fun `uncertain and captcha rejection map to honest states`() {
        val uncertain = RemoteSeatJob(
            "j3", RemoteSeatState.Uncertain, runAt = 1L,
            steps = listOf(RemoteSeatStep("submit", "uncertain", detail = "network_uncertain")),
        )
        val p = RemoteSeatProgress.phases(uncertain)
        assertEquals("unknown", p[4].state)
        assertEquals("unknown", p[5].state)
        assertEquals("结果未知", p[4].statusLabel)

        val exhausted = RemoteSeatJob(
            "j4", RemoteSeatState.Exhausted, runAt = 1L,
            steps = listOf(
                RemoteSeatStep("captcha", "failed", detail = "rejected"),
                RemoteSeatStep("rule", "skipped", seatId = 10L, detail = "only_view"),
            ),
        )
        val ep = RemoteSeatProgress.phases(exhausted)
        assertEquals("fail", ep[3].state)
        assertEquals("跳过", ep[2].statusLabel)
        assertEquals("该座仅支持现场使用", ep[2].detail)
    }

    @Test
    fun `unknown detail code is empty instead of leaking raw text`() {
        assertEquals("", RemoteSeatProgress.detailLabel("THIS IS RAW PORTAL MESSAGE"))
        assertEquals("会话有效", RemoteSeatProgress.detailLabel("verified"))
    }
}
