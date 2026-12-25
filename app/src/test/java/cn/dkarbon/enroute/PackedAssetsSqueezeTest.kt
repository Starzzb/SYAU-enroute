package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.curriculum.CurriculumParse
import org.brotli.dec.BrotliInputStream
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * 内置培养方案资产「精简」后的不变量锁（对应 packed_meta.json 的「精简」段）。
 *
 * 2026-11-21 为压包把培养方案的「培养目标 + 毕业要求」正文压缩成一句话，原 PDF 页码写进
 * 「目标与要求页码」。2026-12-25 内置大纲资产（syllabus/）已整体移除，本测试只保留
 * 培养方案部分的不变量：页码必须存在且落在该专业的「章节页范围」内，事实字段一个不少。
 *
 * 原文全量留档在 在途/curriculum/json/（不进包），要核对去那里查。
 */
class PackedAssetsSqueezeTest {

    private val dir: File = sequenceOf("src/main/assets/curriculum", "app/src/main/assets/curriculum")
        .map { File(it) }
        .firstOrNull { it.isDirectory }
        ?: error("找不到 assets/curriculum")

    private fun text(rel: String): String =
        BrotliInputStream(File(dir, rel).inputStream()).use { it.readBytes().toString(Charsets.UTF_8) }

    private fun lines(rel: String): List<String> = text(rel).split('\n').filter { it.isNotBlank() }

    @Test
    fun `培养方案的目标与要求只剩一句话且页码真实`() {
        val pool = CurriculumParse.pool(text("plans/pool.json.br"))
        val bad = ArrayList<String>()
        var withPages = 0
        for (yr in listOf("2023", "2024", "2025")) {
            for (line in lines("plans/$yr.jsonl.br")) {
                val p = CurriculumParse.plan(line, pool)
                val tag = yr + " " + p.major
                if (p.requirements.isNotBlank()) bad.add(tag + " 毕业要求没删干净")
                if (p.requirementList.isNotEmpty()) bad.add(tag + " 毕业要求列表没清空")
                if (p.goalList.isNotEmpty()) bad.add(tag + " 培养目标列表没清空")
                if (p.goals.length > 120) bad.add(tag + " 培养目标仍有 " + p.goals.length + " 字")
                if (p.goalPages.isEmpty()) continue
                withPages++
                val a = p.goalPages[0]
                val b = if (p.goalPages.size >= 2) p.goalPages[1] else a
                if (a <= 0 || b < a) bad.add(tag + " 页码区间非法 " + a + "-" + b)
                if (p.pageRange.size >= 2 && (a < p.pageRange[0] || b > p.pageRange[1])) {
                    bad.add(tag + " 页码 " + a + "-" + b + " 越出章节页范围 " + p.pageRange)
                }
            }
        }
        assertEquals("没有任何方案带页码，精简字段没写进去", 168, withPages)
        assertEquals("培养方案精简不符合预期：" + bad.take(5) + "，共 " + bad.size + " 处", 0, bad.size)
    }

    @Test
    fun `事实字段一个都没少`() {
        val pool = CurriculumParse.pool(text("plans/pool.json.br"))
        assertEquals("课程行池不能因为瘦身缩水", 5574, pool.size)
        var noCourses = 0
        var noIntro = 0
        for (yr in listOf("2023", "2024", "2025")) {
            for (line in lines("plans/$yr.jsonl.br")) {
                val p = CurriculumParse.plan(line, pool)
                if (p.courses.isEmpty()) noCourses++
                if (p.intro.isBlank()) noIntro++
            }
        }
        assertEquals("有方案展开后没有课程行", 0, noCourses)
        assertEquals("有方案的专业介绍被清空", 0, noIntro)
    }
}
