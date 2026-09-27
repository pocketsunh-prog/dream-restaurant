package com.dreamrestaurant

import com.dreamrestaurant.core.GameAction
import com.dreamrestaurant.core.createNewGame
import com.dreamrestaurant.core.reduce
import com.dreamrestaurant.data.furnitureById
import com.dreamrestaurant.sim.rebuildTables
import org.junit.Test

/**
 * TEMPORARY diagnostic: dumps the default layout (tables + chairs with their
 * resolved facing) so the offline art measurement can use the real coordinates.
 */
class LayoutProbeTest {
    @Test
    fun dumpLayout() {
        val sb = StringBuilder()
        fun log(s: String) { sb.append(s).append('\n') }
        val state = createNewGame(20240101L)
        val l = state.layout
        log("PROBE gridW=${l.gridW} gridH=${l.gridH} door=${l.door.x},${l.door.y}")
        for (it in l.items) {
            val def = furnitureById(it.typeId)
            log(
                "PROBE item uid=${it.uid} type=${it.typeId} cat=${def?.category} " +
                    "xy=(${it.x},${it.y}) wh=(${it.w},${it.h}) rot=${it.rot} " +
                    "rotAuto=${it.rotAuto} rotManual=${it.rotManual}"
            )
        }
        for (t in state.sim.tables) {
            log("PROBE table uid=${t.uid} usable=${t.usable} seats=" +
                t.seats.joinToString(" ") { s -> "(${s.x},${s.y},${s.facing})" })
        }

        // second pass: place tables in an empty area so the auto-chair placement
        // produces chairs on all four sides (including E/W facing ones)
        for ((x, y) in listOf(20 to 2, 17 to 11)) {
            reduce(state, GameAction.PlaceFurniture("table_4b", x, y))
        }
        rebuildTables(state)
        for (it in l.items) {
            val def = furnitureById(it.typeId)
            if (def?.category == "chair" && it.x >= 16) {
                log("PROBE2 chair xy=(${it.x},${it.y}) rotAuto=${it.rotAuto} " +
                    "tableUid=${it.tableUid} chairFor=${it.chairFor}")
            }
        }
        java.io.File("build/probe-layout.txt").writeText(sb.toString())
        println(sb.toString())
    }
}
