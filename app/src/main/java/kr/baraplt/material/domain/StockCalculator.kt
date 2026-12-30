package kr.baraplt.material.domain

object StockCalculator {

    fun currentStock(
        opening: Double,
        inbound: Double,
        outbound: Double,
        scrap: Double,
        adjust: Double,
        usage: Double
    ): Double = opening + inbound - outbound - scrap + adjust - usage

    fun productMaterialCost(usQty: List<Double>, unitPrices: List<Double>): Double {
        require(usQty.size == unitPrices.size)
        return usQty.indices.sumOf { usQty[it] * unitPrices[it] }
    }

    fun materialRatio(materialCost: Double, sellPrice: Double): Double =
        if (sellPrice <= 0.0) 0.0 else materialCost / sellPrice

    fun explodeUsage(
        productions: Map<Long, Int>,
        boms: Map<Long, List<Pair<Long, Double>>>
    ): Map<Long, Double> {
        val usage = mutableMapOf<Long, Double>()
        productions.forEach { (productId, qty) ->
            boms[productId].orEmpty().forEach { (materialId, us) ->
                usage[materialId] = (usage[materialId] ?: 0.0) + qty * us
            }
        }
        return usage
    }

    fun productsUsedByFinished(
        finishedQty: Map<Long, Int>,
        composition: Map<Long, List<Pair<Long, Int>>>
    ): Map<Long, Int> {
        val used = mutableMapOf<Long, Int>()
        finishedQty.forEach { (fgId, qty) ->
            if (qty <= 0) return@forEach
            composition[fgId].orEmpty().forEach { (productId, per) ->
                used[productId] = (used[productId] ?: 0) + qty * per.coerceAtLeast(1)
            }
        }
        return used
    }

    fun addCounts(a: Map<Long, Int>, b: Map<Long, Int>): Map<Long, Int> {
        if (b.isEmpty()) return a
        if (a.isEmpty()) return b
        val out = a.toMutableMap()
        b.forEach { (id, qty) -> out[id] = (out[id] ?: 0) + qty }
        return out
    }

    fun placeCurrent(opening: Int, inbound: Int, support: Int, defect: Int, release: Int = 0): Int =
        opening + inbound - support - defect - release

    /**
     * 완성품 구성 투입은 장소 순서대로 서열 재고에서 뺀다.
     * 재고가 없으면 그 장소는 건너뛰고, 남은 수량은 사내에서 충당한다.
     */
    fun allocateFinished(
        places: List<PlaceMove>,
        finishedUse: Int,
        assigned: Map<Long, Int> = emptyMap()
    ): Pair<List<PlaceStockLine>, Int> {
        var left = finishedUse.coerceAtLeast(0)
        val lines = places.map { place ->
            val before = placeCurrent(place.opening, place.inbound, place.support, place.defect, place.release)
            val fixed = assigned[place.placeId] ?: 0
            val after = before - fixed
            val take = if (after > 0 && left > 0) minOf(after, left) else 0
            left -= take
            PlaceStockLine(
                place.placeId, place.name, place.opening, place.inbound,
                place.support, place.defect, place.release, fixed + take, after - take, place.limit
            )
        }
        return lines to left
    }

    /** 서열이 부족하면 사내에서 충당해, 서열을 안 쓰던 기존 재고 숫자가 갑자기 안 바뀌게 한다. */
    fun splitProductStock(
        opening: Int,
        produced: Int,
        shipped: Int,
        sequenceOpening: Int,
        finishedUse: Int,
        sequenceScrap: Int
    ): ProductStockSplit {
        val inhouse = opening + produced - shipped
        val sequence = sequenceOpening + shipped - finishedUse - sequenceScrap
        return if (sequence >= 0) ProductStockSplit(inhouse, sequence)
        else ProductStockSplit(inhouse + sequence, 0)
    }

    fun productShortfall(current: Int, safetyStock: Int): Int =
        if (safetyStock <= 0) 0 else (safetyStock - current).coerceAtLeast(0)

    fun requiredFromPlans(
        finishedPlans: Map<Long, Int>,
        finishedBom: Map<Long, List<Pair<Long, Int>>>,
        productBoms: Map<Long, List<Pair<Long, Double>>>,
        productShortfalls: Map<Long, Int> = emptyMap(),
        productPlans: Map<Long, Int> = emptyMap(),
        makers: Map<Long, Long> = emptyMap(),
        materialStock: Map<Long, Double> = emptyMap()
    ): Map<Long, Double> {
        val productNeed = productsUsedByFinished(finishedPlans, finishedBom).toMutableMap()
        productPlans.forEach { (productId, qty) ->
            if (qty > 0) productNeed[productId] = maxOf(productNeed[productId] ?: 0, qty)
        }
        productShortfalls.forEach { (productId, qty) ->
            if (qty > 0) productNeed[productId] = (productNeed[productId] ?: 0) + qty
        }
        var need = explodeUsage(productNeed, productBoms)
        // 직접 만드는 자재가 모자라면 그만큼 더 생산해야 하므로, 만드는 데 드는 자재도 필요수량에 넣는다.
        repeat(makers.size) {
            var grew = false
            makers.entries.groupBy({ it.value }, { it.key }).forEach { (materialId, products) ->
                val short = kotlin.math.ceil((need[materialId] ?: 0.0) - (materialStock[materialId] ?: 0.0) - 1e-6).toInt()
                val planned = products.sumOf { productNeed[it] ?: 0 }
                if (short > planned) {
                    val first = products.min()
                    productNeed[first] = (productNeed[first] ?: 0) + short - planned
                    grew = true
                }
            }
            if (!grew) return need
            need = explodeUsage(productNeed, productBoms)
        }
        return need
    }
}
