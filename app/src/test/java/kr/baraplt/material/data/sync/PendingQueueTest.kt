package kr.baraplt.material.data.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingQueueTest {
    @Test
    fun itemSavedWhileSendingStaysInQueue() {
        val before = queue(movement("a"), movement("b"))
        val current = queue(movement("a"), movement("b"), movement("new"))
        val left = PendingQueue.settle(before, after = queue(movement("b")), current = current)
        assertEquals(listOf("b", "new"), uids(left))
    }

    @Test
    fun movementCancelledWhileSendingIsDeletedOnServer() {
        val left = PendingQueue.settle(queue(movement("a")), queue(), current = queue())
        val undo = left.getJSONObject(0)
        assertEquals(1, left.length())
        assertEquals("delete_movement", undo.optString("kind"))
        assertEquals("a", undo.optString("clientUid"))
        assertEquals(100.0, undo.optDouble("qty"), 0.0)
    }

    @Test
    fun itemStillWaitingCanBeCancelledWithoutServerDelete() {
        val before = queue(movement("a"), movement("b"))
        val left = PendingQueue.settle(before, after = queue(movement("b")), current = queue(movement("a")))
        assertEquals(0, left.length())
    }

    @Test
    fun twinDeletesLeaveOneAtATime() {
        val delete = SyncCoordinator.deleteMaterial(3, 7)
        val left = PendingQueue.without(queue(delete, JSONObject(delete.toString())), delete)
        assertEquals(1, left.length())
    }

    @Test
    fun newSaveBlocksRestore() {
        val known = queue(movement("a"))
        assertFalse(PendingQueue.hasNew(known, queue(movement("a"))))
        assertFalse(PendingQueue.hasNew(known, queue()))
        assertTrue(PendingQueue.hasNew(known, queue(movement("a"), movement("b"))))
    }

    @Test
    fun reopenGoesFirstUnlessMonthWasClosedBeforeIt() {
        val reopen = SyncCoordinator.reopen("2026-08")
        val close = SyncCoordinator.close("2026-08")
        assertEquals(1, PendingQueue.leadingReopens(queue(movement("a"), reopen, close)).size)
        assertEquals(0, PendingQueue.leadingReopens(queue(close, reopen)).size)
        assertEquals(1, PendingQueue.leadingReopens(queue(SyncCoordinator.close("2026-07"), reopen)).size)
    }

    @Test
    fun renamedPlaceIsUsedByWaitingDays() {
        val day = SyncCoordinator.sequenceDay(1, "울산", 2, "2026-08-03", 5, 0, 0, "", 2)
        val other = SyncCoordinator.sequenceDay(2, "아산", 2, "2026-08-03", 5, 0, 0, "", 2)
        val next = PendingQueue.renamePlace(queue(day, other), "울산", "울산 A")
        assertEquals(listOf("울산 A", "아산"), next.toObjList().map { it.optString("placeName") })
    }

    @Test
    fun waitingLimitFollowsRenameAndLeavesWithThePlace() {
        val limits = queue(SyncCoordinator.placeLimit("울산", 1, 2, 50), SyncCoordinator.placeLimit("아산", 3, 4, null), movement("a"))
        val renamed = PendingQueue.renamePlace(limits, "울산", "울산 A").toObjList()
        assertEquals("울산 A", renamed[0].optString("placeName"))
        assertTrue(renamed[1].isNull("qty"))
        assertEquals(2, PendingQueue.dropSettings(limits, placeName = "울산").length())
        assertEquals(2, PendingQueue.dropSettings(limits, target = MasterEdits.PRODUCT, codeNo = 4).length())
        assertEquals(3, PendingQueue.dropSettings(limits).length())
    }

    @Test
    fun recountOnTheSameDayIsANewSubmission() {
        fun uid() = SyncCoordinator.stocktake("2026-08", "2026-08-31", mapOf(1L to 5.0), mapOf(1L to 1000))
            .getJSONArray("counts").getJSONObject(0).optString("clientUid")
        val first = uid()
        assertTrue(first != uid())
        assertTrue(first.length <= 64)
    }

    private fun movement(uid: String) =
        SyncCoordinator.movement(1, "INBOUND", 100.0, 10.0, "2026-09-15", "", 1).put("clientUid", uid)

    private fun queue(vararg items: JSONObject) = JSONArray(items.toList())

    private fun uids(arr: JSONArray) = arr.toObjList().map { it.optString("clientUid") }

    @Test
    fun severalNumbersChangeAtOnceWithoutChaining() {
        val queue = JSONArray()
            .put(JSONObject().put("kind", "production").put("codeNo", 1))
            .put(JSONObject().put("kind", "production").put("codeNo", 2))
            .put(JSONObject().put("kind", "movement").put("codeNo", 1))
            .put(JSONObject().put("kind", "stocktake").put("counts", JSONArray().put(JSONObject().put("codeNo", 1))))
        val products = PendingQueue.renumberAll(queue, MasterEdits.PRODUCT, mapOf(1 to 2, 2 to 8))
        assertEquals(listOf(2, 8, 1), (0..2).map { products.getJSONObject(it).getInt("codeNo") })
        val materials = PendingQueue.renumberAll(queue, MasterEdits.MATERIAL, mapOf(1 to 6))
        assertEquals(listOf(1, 2, 6), (0..2).map { materials.getJSONObject(it).getInt("codeNo") })
        assertEquals(6, materials.getJSONObject(3).getJSONArray("counts").getJSONObject(0).getInt("codeNo"))
    }
}
