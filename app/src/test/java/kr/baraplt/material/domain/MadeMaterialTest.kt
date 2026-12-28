package kr.baraplt.material.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MadeMaterialTest {
    private val part = ProductSnapshot(
        id = 1, codeNo = 1, name = "브라켓", sellPrice = 100.0,
        bom = listOf(BomLine(9, 9, "철판", "kg", 20.0, 2.0)),
        monthPlan = 0, produced = 50, opening = 5, safetyStock = 10
    )

    @Test
    fun onlyProductionFromStartDateGoesToMaterial() {
        val lines = MadeMaterial.inflow(
            listOf(MadeMaterial.Link(1, 7, "2026-12-10")),
            listOf(
                DatedQty(1, "2026-12-09", 30),
                DatedQty(1, "2026-12-10", 20),
                DatedQty(1, "2026-12-11", 0),
                DatedQty(2, "2026-12-12", 99)
            )
        )
        assertEquals(listOf(MadeMaterial.Line(1, 7, "2026-12-10", 20)), lines)
    }

    @Test
    fun movedQuantityLeavesProductStockAndSales() {
        val linked = part.copy(madeMaterialId = 7, madeFrom = "2026-12-10", toMaterial = 20)
        assertEquals(35, linked.inhouse)
        assertEquals(3000.0, linked.salesAmount, 0.001)
        assertEquals(1200.0, linked.soldUsageAmount, 0.001)
        assertEquals("투입자재는 만든 만큼 다 쓴다", 2000.0, linked.usageAmount, 0.001)
    }

    @Test
    fun linkedProductRaisesNoStockAlert() {
        assertFalse(part.copy(madeMaterialId = 7, toMaterial = 50).stockLow)
    }

    @Test
    fun materialStockIncludesMadeQuantityButNotPurchaseAmount() {
        val m = MaterialSnapshot(
            id = 7, codeNo = 7, name = "브라켓", unit = "ea", packUnit = "", unitPrice = 40.0,
            safetyStock = 0.0, leadTimeDays = 0, opening = 3.0, inbound = 10.0, outbound = 1.0,
            scrap = 0.0, adjust = 0.0, usage = 12.0, purchaseAmount = 400.0, scrapCost = 0.0, made = 20.0
        )
        assertEquals(20.0, m.current, 0.0001)
        assertEquals(400.0, m.purchaseAmount, 0.0001)
    }

    @Test
    fun shortSelfMadeMaterialAddsItsOwnMaterials() {
        // 2번 단품 10개에 자재 7이 3개씩, 자재 7은 1번 단품이 만들고 1개에 자재 9를 2씩 쓴다.
        val need = StockCalculator.requiredFromPlans(
            finishedPlans = emptyMap(), finishedBom = emptyMap(),
            productBoms = mapOf(2L to listOf(7L to 3.0), 1L to listOf(9L to 2.0)),
            productPlans = mapOf(2L to 10),
            makers = mapOf(1L to 7L),
            materialStock = mapOf(7L to 12.0)
        )
        assertEquals(30.0, need.getValue(7L), 0.0001)
        assertEquals(36.0, need.getValue(9L), 0.0001)
    }

    @Test
    fun loopedPartsStop() {
        val need = StockCalculator.requiredFromPlans(
            finishedPlans = emptyMap(), finishedBom = emptyMap(),
            productBoms = mapOf(1L to listOf(8L to 1.0), 2L to listOf(7L to 1.0)),
            productPlans = mapOf(1L to 5),
            makers = mapOf(1L to 7L, 2L to 8L)
        )
        assertEquals(5.0, need.getValue(8L), 0.0001)
    }

    @Test
    fun finishedPartsAndOwnMaterialCannotBeLinked() {
        assertNotNull(MadeMaterial.blockReason(inFinished = true, inOwnBom = false))
        assertNotNull(MadeMaterial.blockReason(inFinished = false, inOwnBom = true))
        assertNull(MadeMaterial.blockReason(inFinished = false, inOwnBom = false))
    }

    @Test
    fun linkedMaterialCannotBeDeleted() {
        assertNotNull(MaterialDeletePolicy.blockReason(0, 0, makerCount = 1))
    }
}
