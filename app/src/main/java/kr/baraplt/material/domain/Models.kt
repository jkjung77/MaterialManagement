package kr.baraplt.material.domain

enum class UserRole {
    MANAGER,
    STAFF
}

enum class MovementType(val label: String) {
    INBOUND("입고"),
    OUTBOUND("반출"),
    SCRAP("폐기"),
    ADJUST("재고조정")
}

enum class StockStatus {
    OK,
    LOW,
    CRITICAL
}

data class YearMonthKey(val year: Int, val month: Int) {
    val value: String get() = "%04d-%02d".format(year, month)

    fun previous(): YearMonthKey =
        if (month == 1) YearMonthKey(year - 1, 12) else YearMonthKey(year, month - 1)

    fun next(): YearMonthKey =
        if (month == 12) YearMonthKey(year + 1, 1) else YearMonthKey(year, month + 1)

    fun display(): String = "${year}년 ${month}월"

    fun dayCount(): Int = java.time.YearMonth.of(year, month).lengthOfMonth()

    companion object {
        fun parse(value: String): YearMonthKey {
            val parts = value.split("-")
            return YearMonthKey(parts[0].toInt(), parts[1].toInt())
        }

        fun current(): YearMonthKey {
            val now = java.time.LocalDate.now()
            return YearMonthKey(now.year, now.monthValue)
        }
    }
}

data class BomLine(
    val materialId: Long,
    val materialNo: Int,
    val materialName: String,
    val unit: String,
    val unitPrice: Double,
    val usQty: Double
) {
    val lineCost: Double get() = usQty * unitPrice
}

data class MaterialSnapshot(
    val id: Long,
    val codeNo: Int,
    val name: String,
    val unit: String,
    val packUnit: String,
    val unitPrice: Double,
    val safetyStock: Double,
    val leadTimeDays: Int,
    val barcode: String = "",
    val opening: Double,
    val inbound: Double,
    val outbound: Double,
    val scrap: Double,
    val adjust: Double,
    val usage: Double,
    val purchaseAmount: Double,
    val scrapCost: Double,
    val planNeed: Double = 0.0,
    /** 연결된 단품을 생산해서 들어온 수량. 산 것이 아니라 입고금액에는 넣지 않는다. */
    val made: Double = 0.0,
    val makers: List<String> = emptyList()
) {
    val current: Double
        get() = opening + inbound + made - outbound - scrap + adjust - usage

    val usageAmount: Double
        get() = usage * unitPrice

    val status: StockStatus
        get() = when {
            current <= 0.0 -> StockStatus.CRITICAL
            safetyStock > 0 && current <= safetyStock -> StockStatus.LOW
            else -> StockStatus.OK
        }

    val daysCover: Double?
        get() {
            if (usage <= 0.0) return null
            val ym = YearMonthKey.current()
            val days = ym.dayCount().coerceAtLeast(1)
            val daily = usage / days
            if (daily <= 0.0) return null
            return current / daily
        }
}

data class ProductStockSplit(val inhouse: Int, val sequence: Int) {
    val total: Int get() = inhouse + sequence
}

data class PlaceMove(
    val placeId: Long,
    val name: String,
    val opening: Int = 0,
    val inbound: Int = 0,
    val support: Int = 0,
    val defect: Int = 0,
    val release: Int = 0,
    val limit: Int? = null
)

data class PlaceStockLine(
    val placeId: Long,
    val name: String,
    val opening: Int = 0,
    val inbound: Int = 0,
    val support: Int = 0,
    val defect: Int = 0,
    val release: Int = 0,
    val finished: Int = 0,
    val current: Int = 0,
    /** 이 서열장에서 이 단품에 정한 리미트. null이면 단품 안전재고를 따르고, 0이면 경보를 끈 것이다. */
    val limit: Int? = null
) {
    fun limitOr(safetyStock: Int): Int = limit ?: safetyStock

    /** 리미트를 따로 정하지 않은 곳은, 서열을 쓰기 시작한 뒤부터 단품 안전재고로 본다. */
    fun low(safetyStock: Int): Boolean {
        val line = limitOr(safetyStock)
        return line > 0 && current <= line && (limit != null || opening > 0 || inbound > 0)
    }
}

data class ProductSnapshot(
    val id: Long,
    val codeNo: Int,
    val name: String,
    val barcode: String = "",
    val sellPrice: Double,
    val bom: List<BomLine>,
    val monthPlan: Int,
    val produced: Int,
    val finishedRefQty: Int = 0,
    val finishedRefNote: String = "",
    val safetyStock: Int = 0,
    val opening: Int = 0,
    val consumed: Int = 0,
    val supportUse: Int = 0,
    val shipped: Int = 0,
    val sequenceOpening: Int = 0,
    val sequenceScrap: Int = 0,
    val places: List<PlaceStockLine> = emptyList(),
    val foldedFinished: Int = 0,
    val released: Int = 0,
    val madeMaterialId: Long = 0,
    val madeFrom: String = "",
    /** 이달 생산 가운데 자재로 들어간 수량. 단품 재고와 생산금액에서는 뺀다. */
    val toMaterial: Int = 0
) {
    private val kept: Int get() = produced - toMaterial
    private val split: ProductStockSplit
        get() = if (places.isEmpty()) {
            StockCalculator.splitProductStock(
                opening, kept, shipped, sequenceOpening, consumed, sequenceScrap
            )
        } else {
            ProductStockSplit(
                opening + kept - shipped + released - foldedFinished,
                places.sumOf { it.current }
            )
        }
    val inhouse: Int get() = split.inhouse
    val sequence: Int get() = split.sequence
    val current: Int get() = split.total
    val stockLow: Boolean get() = madeMaterialId == 0L && safetyStock > 0 && inhouse <= safetyStock
    val sequenceLow: Boolean
        get() = if (places.isEmpty()) {
            safetyStock > 0 && sequence <= safetyStock && (sequenceOpening > 0 || shipped > 0)
        } else {
            lowPlaces.isNotEmpty()
        }
    val lowPlaces: List<PlaceStockLine> get() = places.filter { it.low(safetyStock) }
    /** 홈의 서열경보 건수. 서열장마다 따로 센다. */
    val sequenceAlerts: Int get() = if (places.isEmpty()) (if (sequenceLow) 1 else 0) else lowPlaces.size
    val sequenceScrapCost: Double get() = sellPrice * sequenceScrap
    val compositionUse: Int
        get() = if (places.isEmpty()) (consumed - supportUse).coerceAtLeast(0) else consumed
    val warehouseSupport: Int
        get() = if (places.isEmpty()) supportUse else places.sumOf { it.support }
    val materialCost: Double get() = bom.sumOf { it.lineCost }
    val materialRatio: Double get() = if (sellPrice <= 0) 0.0 else materialCost / sellPrice
    val usageAmount: Double get() = materialCost * produced
    val soldUsageAmount: Double get() = materialCost * kept
    val salesAmount: Double get() = sellPrice * kept
    val stockAmount: Double get() = sellPrice * current
    val finishedRefLabel: String
        get() = if (finishedRefQty <= 0) "" else {
            val note = if (finishedRefNote.isBlank()) "" else " ($finishedRefNote)"
            "참고 $finishedRefQty$note"
        }
}

data class FinishedSnapshot(
    val id: Long,
    val codeNo: Int,
    val name: String,
    val sellPrice: Double,
    val barcode: String = "",
    val productIds: List<Long>,
    val productNames: List<String>,
    val monthPlan: Int,
    val materialCost: Double,
    val productQtys: List<Int> = emptyList(),
    val placeIds: List<Long> = emptyList(),
    val produced: Int = 0,
    val supportIds: List<Long> = emptyList(),
    val supportNames: List<String> = emptyList(),
    val supportQtys: List<Int> = emptyList(),
    val supportSales: Double = 0.0
) {
    val materialRatio: Double get() = if (sellPrice <= 0) 0.0 else materialCost / sellPrice
    val salesAmount: Double get() = sellPrice * produced + supportSales
    fun qtyAt(index: Int): Int = productQtys.getOrNull(index)?.coerceAtLeast(1) ?: 1
    fun supportQtyAt(index: Int): Int = supportQtys.getOrNull(index)?.coerceAtLeast(1) ?: 1
}

data class MonthReport(
    val yearMonth: YearMonthKey,
    val salesAmount: Double,
    val usageAmount: Double,
    val purchaseAmount: Double,
    val scrapCost: Double,
    val producedQty: Int,
    val inboundQty: Double,
    val stockAmount: Double = 0.0,
    val finishedSalesAmount: Double = 0.0,
    val finishedProducedQty: Int = 0,
    val productStockAmount: Double = 0.0,
    val sequenceScrapCost: Double = 0.0
) {
    val materialRatio: Double get() = if (salesAmount <= 0) 0.0 else usageAmount / salesAmount
    val grade: String
        get() = when {
            salesAmount <= 0 -> "-"
            materialRatio <= 0.55 -> "좋음"
            materialRatio <= 0.70 -> "보통"
            else -> "주의"
        }
}

data class RequiredMaterial(
    val materialId: Long,
    val codeNo: Int,
    val name: String,
    val unit: String,
    val current: Double,
    val required: Double,
    val shortage: Double,
    val leadTimeDays: Int,
    val selfMade: Boolean = false
)
