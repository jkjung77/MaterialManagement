package kr.baraplt.material.data.sync

import kr.baraplt.material.data.entity.FinishedCompositionEntity
import kr.baraplt.material.data.entity.FinishedGoodEntity
import kr.baraplt.material.data.entity.MaterialEntity
import kr.baraplt.material.data.entity.MonthlyPlanEntity
import kr.baraplt.material.data.entity.ProductBomEntity
import kr.baraplt.material.data.entity.ProductEntity
import kr.baraplt.material.data.entity.ProductPlanEntity
import kr.baraplt.material.data.entity.SequencePlaceEntity
import kr.baraplt.material.data.repo.BackupBundle
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MasterEditsTest {
    private val base = BackupBundle(
        materials = listOf(
            MaterialEntity(id = 11, codeNo = 1, name = "볼트", unit = "ea", unitPrice = 10.0),
            MaterialEntity(id = 12, codeNo = 2, name = "너트", unit = "ea", unitPrice = 5.0)
        ),
        products = listOf(
            ProductEntity(id = 21, codeNo = 1, name = "브라켓", madeMaterialId = 12, madeFrom = "2026-12-01"),
            ProductEntity(id = 22, codeNo = 2, name = "커버")
        ),
        bom = listOf(ProductBomEntity(id = 1, productId = 22, materialId = 11, usQty = 2.0)),
        productPlans = listOf(ProductPlanEntity(productId = 21, yearMonth = "2026-12", qty = 100)),
        finished = listOf(FinishedGoodEntity(id = 31, codeNo = 1, name = "완제품")),
        composition = listOf(FinishedCompositionEntity(id = 1, finishedGoodId = 31, productId = 22, placeId = 41)),
        monthlyPlans = listOf(MonthlyPlanEntity(finishedGoodId = 31, yearMonth = "2026-12", qty = 7)),
        sequencePlaces = listOf(SequencePlaceEntity(id = 41, name = "울산"))
    )

    @Test
    fun savingWithoutChangeSendsNothing() {
        val after = base.copy(
            materials = base.materials.map { it.copy(updatedAt = 1) },
            bom = base.bom.map { it.copy(id = 99, sortOrder = 5) },
            composition = base.composition.map { it.copy(id = 99) }
        )
        assertTrue(MasterEdits.changed(base, after).isEmpty())
        val body = MasterEdits.body(JSONArray(), after)
        body.keys().forEach { assertEquals(it, 0, body.getJSONArray(it).length()) }
    }

    @Test
    fun onlyTheEditedFieldIsSent() {
        val after = base.copy(materials = base.materials.map { if (it.id == 11L) it.copy(unitPrice = 12.0) else it })
        val body = MasterEdits.body(record(MasterEdits.changed(base, after)), after)
        val row = body.getJSONArray("materials").single()
        assertEquals(setOf("id", "codeNo", "unitPrice"), row.keys().asSequence().toSet())
        assertEquals(12.0, row.getDouble("unitPrice"), 0.0)
        assertEquals(0, body.getJSONArray("products").length())
        assertEquals(0, body.getJSONArray("bom").length())
    }

    @Test
    fun bomPlansAndCompositionGoByNumber() {
        val after = base.copy(
            bom = base.bom + ProductBomEntity(productId = 22, materialId = 12, usQty = 3.0, sortOrder = 1),
            productPlans = base.productPlans.map { it.copy(qty = 0) },
            composition = base.composition.map { it.copy(qty = 4) },
            monthlyPlans = base.monthlyPlans + MonthlyPlanEntity(finishedGoodId = 31, yearMonth = "2027-01", qty = 9)
        )
        val body = MasterEdits.body(record(MasterEdits.changed(base, after)), after)
        val bom = body.getJSONArray("bom").single()
        assertEquals(2, bom.getInt("codeNo"))
        assertEquals(listOf(1, 2), bom.getJSONArray("lines").toObjList().map { it.getInt("codeNo") })
        assertEquals(0, body.getJSONArray("productPlans").single().getInt("qty"))
        assertEquals("2027-01", body.getJSONArray("monthlyPlans").single().getString("yearMonth"))
        assertEquals("울산", body.getJSONArray("composition").single().getJSONArray("lines").single().getString("placeName"))
        assertEquals(0, body.getJSONArray("support").length())
    }

    @Test
    fun newNumberKeepsTheFirstNumberAndMovesWaitingEntries() {
        val waiting = JSONArray(listOf(SyncCoordinator.movement(12, "INBOUND", 1.0, 5.0, "2026-12-01", "", 2), SyncCoordinator.production(22, "2026-12-01", 1, 2)))
        val once = renumber(base, 12, 5)
        val twice = renumber(once, 12, 6)
        val first = MasterEdits.changed(base, once)
        assertEquals("연결된 단품은 고친 것이 아니다", 1, first.size)
        val queue = MasterEdits.record(MasterEdits.record(waiting, first), MasterEdits.changed(once, twice))
        assertEquals(6, queue.getJSONObject(0).getInt("codeNo"))
        assertEquals("단품 번호는 그대로", 2, queue.getJSONObject(1).getInt("codeNo"))
        assertEquals(2, MasterEdits.serverNo(queue, MasterEdits.MATERIAL, 6))
        val sent = MasterEdits.body(queue, twice).getJSONArray("renumbers").single()
        assertEquals(2 to 6, sent.getInt("from") to sent.getInt("to"))
    }

    @Test
    fun itemMadeOfflineIsNotRenumberedOnTheServer() {
        val made = base.copy(products = base.products + ProductEntity(id = 23, codeNo = 7, name = "신규"))
        val moved = made.copy(products = made.products.map { if (it.id == 23L) it.copy(codeNo = 8) else it })
        val queue = MasterEdits.record(record(MasterEdits.changed(base, made)), MasterEdits.changed(made, moved))
        val body = MasterEdits.body(queue, moved)
        assertEquals(0, body.getJSONArray("renumbers").length())
        val row = body.getJSONArray("products").single()
        assertTrue(row.getBoolean("new"))
        assertEquals(8 to "신규", row.getInt("codeNo") to row.getString("name"))
    }

    @Test
    fun editedLinkIsSentByMaterialNumber() {
        val body = MasterEdits.body(JSONArray(listOf(MadeLinkSync.edit(1))), base)
        val row = body.getJSONArray("products").single()
        assertEquals(2 to "2026-12-01", row.getInt("madeMaterialNo") to row.getString("madeFrom"))
        assertFalse(row.has("name"))
    }

    @Test
    fun onlyNewPlacesAreSent() {
        val renamed = base.copy(sequencePlaces = listOf(SequencePlaceEntity(id = 41, name = "울산 A")))
        assertTrue(MasterEdits.changed(base, renamed).isEmpty())
        val added = base.copy(sequencePlaces = base.sequencePlaces + SequencePlaceEntity(id = 42, name = "아산"))
        val queue = record(MasterEdits.changed(base, added))
        assertEquals(setOf("아산"), MasterEdits.places(queue))
        assertEquals(setOf("평택"), MasterEdits.places(PendingQueue.renamePlace(queue, "아산", "평택")))
    }

    private fun renumber(bundle: BackupBundle, id: Long, no: Int) =
        bundle.copy(materials = bundle.materials.map { if (it.id == id) it.copy(codeNo = no) else it })

    private fun record(edits: List<JSONObject>) = MasterEdits.record(JSONArray(), edits)

    private fun JSONArray.single(): JSONObject = toObjList().single()

    @Test
    fun newItemCarriesTheSameMarkEveryTimeItIsSent() {
        val after = base.copy(products = base.products + ProductEntity(id = 23, codeNo = 3, name = "새 단품"))
        val queue = record(MasterEdits.changed(base, after))
        val uid = MasterEdits.newUid(queue, MasterEdits.PRODUCT, 3)
        assertTrue(uid.isNotBlank())
        repeat(2) { assertEquals(uid, MasterEdits.body(queue, after).getJSONArray("products").single().getString("uid")) }
        assertEquals("", MasterEdits.newUid(queue, MasterEdits.PRODUCT, 1))
        assertEquals("", MasterEdits.newUid(queue, MasterEdits.MATERIAL, 3))
        // 올리기 전에 번호를 바꿔도 같은 항목이다.
        val nine = after.copy(products = after.products.map { if (it.id == 23L) it.copy(codeNo = 9) else it })
        val moved = MasterEdits.record(queue, MasterEdits.changed(after, nine))
        assertEquals(uid, MasterEdits.newUid(moved, MasterEdits.PRODUCT, 9))
    }

    @Test
    fun numbersFromTheServerAreReadByKind() {
        val reply = JSONArray(
            listOf(
                JSONObject().put("target", "product").put("from", 5).put("to", 7),
                JSONObject().put("target", "material").put("from", 2).put("to", 4)
            )
        )
        assertEquals(mapOf("product" to mapOf(5 to 7), "material" to mapOf(2 to 4)), MasterEdits.numbers(reply))
        assertTrue(MasterEdits.numbers(null).isEmpty())
    }

    @Test
    fun itemMadeWhileSendingMovesOutOfTheWay() {
        assertEquals(mapOf(5 to 6, 6 to 7), MasterEdits.makeRoom(mapOf(5 to 6), setOf(1, 5, 6)))
        assertEquals(mapOf(5 to 6), MasterEdits.makeRoom(mapOf(5 to 6), setOf(1, 5)))
        assertEquals(mapOf(1 to 2, 2 to 8), MasterEdits.makeRoom(mapOf(1 to 2, 2 to 8), setOf(1, 2)))
    }
}
