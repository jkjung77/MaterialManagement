package kr.baraplt.material.data.sync

import kr.baraplt.material.data.entity.MaterialEntity
import kr.baraplt.material.data.entity.OpeningStockEntity
import kr.baraplt.material.data.entity.ProductEntity
import kr.baraplt.material.data.entity.ProductOpeningEntity
import kr.baraplt.material.data.entity.SequencePlaceEntity
import kr.baraplt.material.data.entity.SequencePlaceOpeningEntity
import kr.baraplt.material.data.repo.BackupBundle
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpeningEditsTest {
    private val base = BackupBundle(
        materials = listOf(MaterialEntity(id = 11, codeNo = 1, name = "볼트", unit = "ea", unitPrice = 1.0)),
        products = listOf(ProductEntity(id = 21, codeNo = 2, name = "브라켓")),
        openings = listOf(OpeningStockEntity(materialId = 11, yearMonth = "2026-12", qty = 5.0)),
        productOpenings = listOf(ProductOpeningEntity(productId = 21, yearMonth = "2026-12", qty = 7)),
        sequencePlaces = listOf(SequencePlaceEntity(id = 31, name = "울산")),
        sequencePlaceOpenings = listOf(SequencePlaceOpeningEntity(placeId = 31, productId = 21, yearMonth = "2026-12", qty = 9))
    )

    @Test
    fun renamingAnItemSendsNoOpening() {
        val after = base.copy(
            materials = base.materials.map { it.copy(name = "너트") },
            openings = base.openings + OpeningStockEntity(materialId = 11, yearMonth = "2027-01", qty = 0.0)
        )
        assertTrue(OpeningEdits.changed(base, after).isEmpty())
    }

    @Test
    fun onlyChangedOpeningsAreSentAndRemovedMeansZero() {
        val after = base.copy(
            openings = listOf(OpeningStockEntity(materialId = 11, yearMonth = "2026-12", qty = 12.0)),
            productOpenings = listOf(ProductOpeningEntity(productId = 21, yearMonth = "2026-12", qty = 0)),
            sequencePlaceOpenings = emptyList()
        )
        val edits = OpeningEdits.changed(base, after).associateBy { it.getString("target") }
        assertEquals(listOf(1, 2, 2), listOf("material", "product", "place").map { edits.getValue(it).getInt("codeNo") })
        assertEquals(listOf(12.0, 0.0, 0.0), listOf("material", "product", "place").map { edits.getValue(it).getDouble("qty") })
        assertEquals("울산", edits.getValue("place").getString("placeName"))
    }

    @Test
    fun deletedItemTakesItsWaitingOpeningAlong() {
        val after = base.copy(openings = emptyList(), productOpenings = emptyList())
        val queue = JSONArray(OpeningEdits.changed(base, after))
        assertEquals("product", PendingQueue.dropSettings(queue, target = MasterEdits.MATERIAL, codeNo = 1).getJSONObject(0).getString("target"))
        assertEquals(2, PendingQueue.dropSettings(queue, target = MasterEdits.MATERIAL, codeNo = 2).length())
    }
}
