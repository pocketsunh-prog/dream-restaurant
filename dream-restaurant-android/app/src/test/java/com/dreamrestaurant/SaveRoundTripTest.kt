package com.dreamrestaurant

import com.dreamrestaurant.core.GameAction
import com.dreamrestaurant.core.GameState
import com.dreamrestaurant.core.SaveManager
import com.dreamrestaurant.core.createNewGame
import com.dreamrestaurant.core.reduce
import com.dreamrestaurant.data.furnitureById
import com.dreamrestaurant.sim.findAutoPlace
import com.dreamrestaurant.sim.rebuildTables
import com.dreamrestaurant.ui.FileSaveStorage
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 存讀檔往返（檔案式儲存）+ 舊版「桌椅分開」存檔的遷移 */
class SaveRoundTripTest {

    /** 把桌椅套組放在一個真的空位（開局平面圖幾乎擺滿了，不能寫死座標） */
    private fun placeFirstFreeTableSet(state: GameState, typeId: String): Boolean {
        val spot = findAutoPlace(state.layout, typeId) ?: return false
        val res = reduce(state, GameAction.PlaceFurniture(typeId, spot.x.toInt(), spot.y.toInt()))
        assertTrue("買不下 $typeId：${res.error}", res.ok)
        return true
    }

    @Test
    fun saveThenLoadRestoresState() {
        val dir = File("build/tmp-save-${System.nanoTime()}")
        try {
            val mgr = SaveManager(FileSaveStorage(dir))
            val state = createNewGame(20240101)
            state.day = 7
            placeFirstFreeTableSet(state, "table_set_2a")
            state.cash = 123456.0   // 買完之後才設定，這樣存檔／讀檔的現金才有可比基準

            val saved = mgr.save(state, "auto")
            assertTrue(saved.error ?: "ok", saved.ok)

            val slots = mgr.listSlots()
            val auto = slots.firstOrNull { it.slot == "auto" }
            assertTrue("沒有列出 auto 槽位", auto != null)
            assertEquals(7, auto!!.day)
            assertEquals(123456.0, auto.cash!!, 0.001)
            assertTrue(auto.savedAt != null)

            val res = mgr.load("auto")
            assertTrue(res.error ?: "ok", res.ok)
            val loaded = res.state!!
            assertEquals(7, loaded.day)
            assertEquals(123456.0, loaded.cash, 0.001)
            assertEquals(state.stars, loaded.stars)
            assertEquals(state.menu.map { it.dishId }, loaded.menu.map { it.dishId })
            assertEquals(state.staff.size, loaded.staff.size)
            assertEquals(state.layout.items.size, loaded.layout.items.size)
            assertEquals(state.layout.items.lastOrNull()?.typeId, loaded.layout.items.lastOrNull()?.typeId)
            // 桌椅套組的椅子是傢俱自己的資料，往返後必須一模一樣
            val a = state.layout.items.last { furnitureById(it.typeId)?.category == "table" }
            val b = loaded.layout.items.last { furnitureById(it.typeId)?.category == "table" }
            assertEquals(a.uid, b.uid)
            assertEquals(a.chairs?.size ?: 0, b.chairs?.size ?: 0)
            assertEquals(
                a.chairs?.map { Triple(it.x, it.y, it.facing) },
                b.chairs?.map { Triple(it.x, it.y, it.facing) }
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * 舊存檔（桌椅分開）讀進來要能自動合併：
     *  * `table_4b` → `table_set_4b`
     *  * 獨立的 `chair_wood` 品項折進母桌的 chairs 後從 items 消失
     *  * 認不到母桌的孤兒椅直接丟掉
     *  * 座位數量與面向要和原本一致
     */
    @Test
    fun legacySeparateChairsAreMergedOnLoad() {
        val dir = File("build/tmp-save-legacy-${System.nanoTime()}")
        try {
            val mgr = SaveManager(FileSaveStorage(dir))
            val state = createNewGame(20240101)
            // 造一份舊格式的存檔：一張 4 人桌 + 4 張獨立椅子（含一張孤兒椅）
            val items = JSONArray()
            items.put(
                JSONObject()
                    .put("uid", "t1").put("typeId", "table_4b")
                    .put("x", 5).put("y", 6).put("w", 2).put("h", 2).put("rot", 0)
                    .put("durability", 100).put("broken", false)
                    .put("chairUids", JSONArray(listOf("c1", "c2", "c3", "c4")))
            )
            for ((i, xy) in listOf(5 to 5, 6 to 5, 5 to 8, 6 to 8).withIndex()) {
                val rot = if (xy.second < 6) 0 else 2   // 0 = 面向 S（北側的椅子）
                items.put(
                    JSONObject()
                        .put("uid", "c${i + 1}").put("typeId", "chair_wood")
                        .put("x", xy.first).put("y", xy.second).put("w", 1).put("h", 1)
                        .put("rot", 0).put("rotAuto", rot)
                        .put("durability", 100).put("broken", false)
                        .put("autoChair", true).put("chairFor", "t1").put("tableUid", "t1")
                )
            }
            items.put(
                JSONObject()
                    .put("uid", "orphan").put("typeId", "chair_wood")
                    .put("x", 20).put("y", 14).put("w", 1).put("h", 1).put("rot", 0)
                    .put("durability", 100).put("broken", false)
                    .put("autoChair", true).put("chairFor", "does-not-exist")
            )
            val payload = JSONObject()
                .put("version", 4)
                .put("savedAt", "2024-01-01T00:00:00.000Z")
                .put("label", "legacy")
                .put(
                    "state",
                    JSONObject()
                        .put("day", 3).put("cash", 5000.0).put("stars", 1)
                        .put("menu", JSONArray()).put("staff", JSONArray())
                        .put("stock", JSONObject()).put("store", JSONObject())
                        .put("suppliers", JSONArray()).put("uiQueue", JSONArray()).put("log", JSONArray())
                        .put("settings", JSONObject())
                        .put("stats", JSONObject())
                        .put("sim", JSONObject())
                        .put(
                            "layout",
                            JSONObject()
                                .put("gridW", state.layout.gridW).put("gridH", state.layout.gridH)
                                .put("tiles", JSONArray(state.layout.tiles))
                                .put("items", items)
                                .put("door", JSONObject().put("x", 12.0).put("y", 16.0))
                                .put("outside", JSONObject().put("x", 12.0).put("y", 16.5))
                                .put("kitchenTiles", JSONArray())
                                .put("passTiles", JSONArray())
                                .put("restroomTiles", JSONArray())
                                .put(
                                    "sidewalk",
                                    JSONObject().put("y", 16.5).put("x0", 1).put("x1", 24)
                                )
                        )
                )
            mgr.saveRawForTest("legacy", payload.toString())

            val res = mgr.load("legacy")
            assertTrue(res.error ?: "ok", res.ok)
            val loaded = res.state!!
            // 舊 id 換成套組 id
            val table = loaded.layout.items.firstOrNull { it.uid == "t1" }
            assertNotNull("桌子應該還在", table)
            assertEquals("table_set_4b", table!!.typeId)
            // 椅子不再是獨立品項
            assertEquals(0, loaded.layout.items.count { it.typeId.startsWith("chair_") })
            assertEquals(1, loaded.layout.items.size)
            // 母桌拿到 4 張椅子，孤兒椅沒有被算進來
            assertEquals(4, table.chairs?.size ?: 0)
            assertEquals(
                listOf(5 to 5, 6 to 5, 5 to 8, 6 to 8).map { it.first to it.second }.toSet(),
                table.chairs!!.map { it.x to it.y }.toSet()
            )
            // 面向要和舊存檔一致（北側的椅子面向桌子＝S，南側＝N）
            assertEquals("S", table.chairs!!.first { it.y == 5 }.facing)
            // 實際跑一次 rebuildTables，確認座位推導得出來
            val t2 = rebuildTables(loaded).firstOrNull { it.uid == "t1" }
            assertNotNull("桌子應該被 rebuildTables 收進來", t2)
            assertTrue("至少要有一個座位", (t2!!.seats.size) > 0)
            assertTrue("座位數不該超過 def.seats", t2.seats.size <= 4)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun manualSlotsAreListed() {
        val dir = File("build/tmp-save2-${System.nanoTime()}")
        try {
            val mgr = SaveManager(FileSaveStorage(dir))
            val state = createNewGame(20240101)
            assertTrue(mgr.save(state, "3").ok)

            val slots = mgr.listSlots()
            assertEquals(listOf("1", "2", "3", "4", "5", "auto"), slots.map { it.slot })
            assertEquals(1, slots[2].day)
            assertTrue(slots[2].savedAt != null)
            assertTrue(slots[0].savedAt == null)
            assertTrue(mgr.load("1").ok.not())
        } finally {
            dir.deleteRecursively()
        }
    }
}
