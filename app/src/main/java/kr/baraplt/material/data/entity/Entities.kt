package kr.baraplt.material.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "materials", indices = [Index(value = ["codeNo"], unique = true)])
data class MaterialEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val codeNo: Int,
    val name: String,
    val unit: String,
    val packUnit: String = "",
    val unitPrice: Double,
    val safetyStock: Double = 0.0,
    val leadTimeDays: Int = 0,
    val note: String = "",
    val isActive: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
    val barcode: String = ""
)

@Entity(
    tableName = "opening_stocks",
    indices = [Index(value = ["materialId", "yearMonth"], unique = true)]
)
data class OpeningStockEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val materialId: Long,
    val yearMonth: String,
    val qty: Double
)

@Entity(tableName = "stock_movements", indices = [Index(value = ["occurredOn"]), Index(value = ["materialId"])])
data class StockMovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val materialId: Long,
    val type: String,
    val qty: Double,
    val unitPrice: Double,
    val occurredOn: String,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val createdBy: String = ""
)

@Entity(tableName = "products", indices = [Index(value = ["codeNo"], unique = true)])
data class ProductEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val codeNo: Int,
    val name: String,
    val sellPrice: Double = 0.0,
    val isActive: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
    val barcode: String = "",
    val safetyStock: Int = 0,
    /** 생산하면 입고될 자재. 0이면 단품 재고로만 센다. */
    val madeMaterialId: Long = 0,
    /** 이 날짜(yyyy-MM-dd)부터 생산한 수량이 자재로 들어간다. */
    val madeFrom: String = ""
)

@Entity(
    tableName = "product_openings",
    indices = [Index(value = ["productId", "yearMonth"], unique = true)]
)
data class ProductOpeningEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val yearMonth: String,
    val qty: Int,
    val sequenceQty: Int = 0
)

@Entity(
    tableName = "product_bom",
    indices = [Index(value = ["productId", "materialId"], unique = true)]
)
data class ProductBomEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val materialId: Long,
    val usQty: Double,
    val sortOrder: Int = 0
)

@Entity(
    tableName = "daily_production",
    indices = [Index(value = ["productId", "workDate"], unique = true)]
)
data class DailyProductionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val workDate: String,
    val qty: Int
)

@Entity(
    tableName = "product_plans",
    indices = [Index(value = ["productId", "yearMonth"], unique = true)]
)
data class ProductPlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val yearMonth: String,
    val qty: Int
)

@Entity(tableName = "finished_goods", indices = [Index(value = ["codeNo"], unique = true)])
data class FinishedGoodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val codeNo: Int,
    val name: String,
    val sellPrice: Double = 0.0,
    val isActive: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
    val barcode: String = ""
)

@Entity(
    tableName = "finished_composition",
    indices = [Index(value = ["finishedGoodId", "productId"], unique = true)]
)
data class FinishedCompositionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val finishedGoodId: Long,
    val productId: Long,
    val sortOrder: Int = 0,
    val qty: Int = 1,
    val placeId: Long = 0
)

@Entity(
    tableName = "finished_production",
    indices = [Index(value = ["finishedGoodId", "workDate"], unique = true)]
)
data class FinishedProductionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val finishedGoodId: Long,
    val workDate: String,
    val qty: Int
)

@Entity(
    tableName = "monthly_plans",
    indices = [Index(value = ["finishedGoodId", "yearMonth"], unique = true)]
)
data class MonthlyPlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val finishedGoodId: Long,
    val yearMonth: String,
    val qty: Int
)

@Entity(tableName = "month_closes")
data class MonthCloseEntity(
    @PrimaryKey val yearMonth: String,
    val closedAt: Long,
    val closedBy: String
)

@Entity(
    tableName = "sequence_shipments",
    indices = [Index(value = ["productId", "workDate"], unique = true)]
)
data class SequenceShipmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val workDate: String,
    val qty: Int
)

@Entity(
    tableName = "sequence_scraps",
    indices = [Index(value = ["productId", "workDate"], unique = true)]
)
data class SequenceScrapEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val workDate: String,
    val qty: Int,
    val note: String = ""
)

@Entity(tableName = "sequence_places", indices = [Index(value = ["name"], unique = true)])
data class SequencePlaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortOrder: Int = 0,
    val isActive: Boolean = true
)

@Entity(
    tableName = "sequence_days",
    indices = [Index(value = ["placeId", "productId", "workDate"], unique = true)]
)
data class SequenceDayEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val placeId: Long,
    val productId: Long,
    val workDate: String,
    val inbound: Int = 0,
    val supportQty: Int = 0,
    val defect: Int = 0,
    val note: String = "",
    val releaseQty: Int = 0
)

@Entity(
    tableName = "sequence_place_openings",
    indices = [Index(value = ["placeId", "productId", "yearMonth"], unique = true)]
)
data class SequencePlaceOpeningEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val placeId: Long,
    val productId: Long,
    val yearMonth: String,
    val qty: Int
)

/** 서열장마다 단품별로 정한 리미트. 월과 상관없이 하나다. */
@Entity(
    tableName = "sequence_place_limits",
    indices = [Index(value = ["placeId", "productId"], unique = true)]
)
data class SequencePlaceLimitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val placeId: Long,
    val productId: Long,
    val qty: Int
)

@Entity(
    tableName = "finished_support",
    indices = [Index(value = ["finishedGoodId", "productId"], unique = true)]
)
data class FinishedSupportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val finishedGoodId: Long,
    val productId: Long,
    val sortOrder: Int = 0,
    val qty: Int = 1
)
