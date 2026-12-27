package cn.dkarbon.enroute

import cn.dkarbon.enroute.data.map.MapContribute
import cn.dkarbon.enroute.data.map.MapDataset
import cn.dkarbon.enroute.data.map.MapEdit
import cn.dkarbon.enroute.data.map.MapEdits
import cn.dkarbon.enroute.data.map.MapEditsCodec
import cn.dkarbon.enroute.data.map.MapEditsOps
import cn.dkarbon.enroute.data.map.MapFeature
import cn.dkarbon.enroute.data.map.MapPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 地图编辑重写契约（2026-12-27） */
class MapEditAndHitContractTest {

    private fun feature() = MapFeature(
        id = "f19", name = "内置教学楼", kind = "学科楼",
        rings = listOf(listOf(MapPoint(0.0, 0.0), MapPoint(10.0, 0.0), MapPoint(10.0, 10.0))),
        props = mapOf("楼层" to "4"),
        areaPx = 100.0,
    )

    @Test
    fun `清空字段后不会被弹回旧值且绝不自动生成删除服务器的补丁`() {
        var e = MapEdits(mapVersion = "2026.12.24-1")
        e = MapEditsOps.addField(e, "楼层")
        // 用户把字段清空重输（空串）
        e = MapEditsOps.setField(e, "f19", "楼层", "")
        val rows = MapDataset.rows(feature(), e, null, listOf("楼层"))
        assertEquals("用户清空字段后输入框必须显示空串而不是弹回内置值", "", rows.first { it.name == "楼层" }.value)

        // 生成上传补丁：本地空串绝不发 op=delete
        val patches = MapContribute.patchesFrom(e)
        assertTrue("本地清空不得生成 delete 补丁污染线上共享数据", patches.isEmpty())

        // 用户输入新值 → 生成 set 补丁
        e = MapEditsOps.setField(e, "f19", "楼层", "6")
        val rows2 = MapDataset.rows(feature(), e, null, listOf("楼层"))
        assertEquals("6", rows2.first { it.name == "楼层" }.value)
        assertEquals("待上传", MapDataset.label(rows2.first { it.name == "楼层" }.source))
        val ps = MapContribute.patchesFrom(e)
        assertEquals(1, ps.size)
        assertEquals("set", ps[0].op)
        assertEquals("6", ps[0].value)

        // 编码落盘再读回不丢值
        val restored = MapEditsCodec.fromJson(MapEditsCodec.toJson(e))!!
        assertEquals("6", restored.features["f19"]?.fields?.get("楼层"))
    }

    @Test
    fun `名称输入空格与清空重输都不被内置或服务器值弹回`() {
        var e = MapEdits(mapVersion = "2026.12.24-1")
        val ds = MapDataset.Dataset(features = mapOf("f19" to mapOf("name" to "服务器名称")))
        // 改名称（中间带空格打字过程）
        e = MapEditsOps.setName(e, "f19", "新 图书馆")
        assertEquals("新 图书馆", MapDataset.effectiveName(feature(), e, ds).first)
        // 清空名称输入框准备重输
        e = MapEditsOps.setName(e, "f19", "")
        assertEquals("清空名称输入框不能被弹回服务器名称", "", MapDataset.effectiveName(feature(), e, ds).first)
    }

    @Test
    fun `服务器共建代号随 rows 下发供界面显示`() {
        val ds = MapDataset.Dataset(
            features = mapOf("f19" to mapOf("备注" to "有电梯")),
            fieldBy = mapOf("f19" to mapOf("备注" to "#1234567890")),
        )
        val rows = MapDataset.rows(feature(), MapEdits(), ds, emptyList())
        val r = rows.first { it.name == "备注" }
        assertEquals("共建", MapDataset.label(r.source))
        assertEquals("#1234567890", r.byLabel)
        assertTrue(r.editable)
    }
}
