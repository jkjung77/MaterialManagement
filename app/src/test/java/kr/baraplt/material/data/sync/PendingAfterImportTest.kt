package kr.baraplt.material.data.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingAfterImportTest {
    @Test
    fun deletingUnsentMovementCancelsOnlyOneOfTwins() {
        val queue = JSONArray(listOf(movement("a", 5.0), movement("b"), movement("c")))
        val left = PendingAfterImport.cancelUnsentMovement(queue, key())!!
        assertEquals(listOf("a", "c"), left.toObjList().map { it.optString("clientUid") })
    }

    @Test
    fun sentMovementIsNotFoundInQueue() {
        assertNull(PendingAfterImport.cancelUnsentMovement(JSONArray(listOf(movement("a", 5.0))), key()))
    }

    @Test
    fun acceptedItemsLeaveTheQueue() {
        val queue = JSONArray(listOf(movement("a"), movement("b"), SyncCoordinator.close("2026-09")))
        val left = PendingAfterImport.dropAccepted(queue, JSONArray(listOf(JSONObject().put("clientUid", "a"))))
        assertEquals(listOf("movement", "close"), left.toObjList().map { it.optString("kind") })
    }

    @Test
    fun missingLimitsStayMissing() {
        assertEquals(false, PendingAfterImport.stripOrphans(JSONObject()).has("sequencePlaceLimits"))
        val snap = JSONObject("""{"products":[{"id":1}],"sequencePlaceLimits":[{"productId":1},{"productId":9}]}""")
        assertEquals(1, PendingAfterImport.stripOrphans(snap).getJSONArray("sequencePlaceLimits").length())
    }

    @Test
    fun rejectionTellsWhichItem() {
        val rejected = JSONObject().put("clientUid", "a").put("message", "마감된 달입니다")
        assertEquals(
            "마감된 달입니다(NO.1 · 2026-09-15).",
            PendingAfterImport.describe(rejected, listOf(movement("a")))
        )
    }

    private fun movement(uid: String, qty: Double = 100.0) =
        SyncCoordinator.movement(1, "INBOUND", qty, 100.0, "2026-09-15", "", 1).put("clientUid", uid)

    private fun key() = PendingAfterImport.MovementKey(1, 1, "INBOUND", 100.0, "2026-09-15", 100.0)
}
