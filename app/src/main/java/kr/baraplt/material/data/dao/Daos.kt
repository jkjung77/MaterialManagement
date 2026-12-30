package kr.baraplt.material.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import kr.baraplt.material.data.entity.DailyProductionEntity
import kr.baraplt.material.data.entity.FinishedCompositionEntity
import kr.baraplt.material.data.entity.FinishedGoodEntity
import kr.baraplt.material.data.entity.FinishedProductionEntity
import kr.baraplt.material.data.entity.ProductOpeningEntity
import kr.baraplt.material.data.entity.MaterialEntity
import kr.baraplt.material.data.entity.MonthCloseEntity
import kr.baraplt.material.data.entity.MonthlyPlanEntity
import kr.baraplt.material.data.entity.OpeningStockEntity
import kr.baraplt.material.data.entity.ProductBomEntity
import kr.baraplt.material.data.entity.ProductEntity
import kr.baraplt.material.data.entity.ProductPlanEntity
import kr.baraplt.material.data.entity.SequenceDayEntity
import kr.baraplt.material.data.entity.SequencePlaceEntity
import kr.baraplt.material.data.entity.SequencePlaceLimitEntity
import kr.baraplt.material.data.entity.SequencePlaceOpeningEntity
import kr.baraplt.material.data.entity.SequenceScrapEntity
import kr.baraplt.material.data.entity.SequenceShipmentEntity
import kr.baraplt.material.data.entity.FinishedSupportEntity
import kr.baraplt.material.data.entity.StockMovementEntity

@Dao
interface MaterialDao {
    @Query("SELECT * FROM materials WHERE isActive = 1 ORDER BY codeNo")
    fun observeActive(): Flow<List<MaterialEntity>>

    @Query("SELECT * FROM materials ORDER BY codeNo")
    fun observeAll(): Flow<List<MaterialEntity>>

    @Query("SELECT * FROM materials ORDER BY codeNo")
    suspend fun getAll(): List<MaterialEntity>

    @Query("SELECT * FROM materials WHERE id = :id")
    suspend fun get(id: Long): MaterialEntity?

    @Query("SELECT COALESCE(MAX(codeNo), 0) FROM materials")
    suspend fun maxCode(): Int

    @Insert
    suspend fun insert(item: MaterialEntity): Long

    @Insert
    suspend fun insertAll(items: List<MaterialEntity>): List<Long>

    @Update
    suspend fun update(item: MaterialEntity)

    @Query("DELETE FROM materials")
    suspend fun clear()

    @Query("DELETE FROM materials WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface OpeningStockDao {
    @Query("SELECT * FROM opening_stocks WHERE yearMonth = :yearMonth")
    suspend fun forMonth(yearMonth: String): List<OpeningStockEntity>

    @Query("SELECT * FROM opening_stocks WHERE yearMonth = :yearMonth")
    fun observeMonth(yearMonth: String): Flow<List<OpeningStockEntity>>

    @Query("SELECT * FROM opening_stocks")
    suspend fun getAll(): List<OpeningStockEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: OpeningStockEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<OpeningStockEntity>)

    @Query("DELETE FROM opening_stocks")
    suspend fun clear()

    @Query("DELETE FROM opening_stocks WHERE materialId = :materialId")
    suspend fun deleteForMaterial(materialId: Long)
}

@Dao
interface MovementDao {
    @Query("SELECT * FROM stock_movements WHERE occurredOn LIKE :prefix || '%' ORDER BY occurredOn DESC, createdAt DESC")
    fun observeMonth(prefix: String): Flow<List<StockMovementEntity>>

    @Query("SELECT * FROM stock_movements ORDER BY occurredOn DESC, createdAt DESC")
    fun observeAll(): Flow<List<StockMovementEntity>>

    @Query("SELECT * FROM stock_movements WHERE occurredOn LIKE :prefix || '%'")
    suspend fun forMonth(prefix: String): List<StockMovementEntity>

    @Query("SELECT * FROM stock_movements")
    suspend fun getAll(): List<StockMovementEntity>

    @Insert
    suspend fun insert(item: StockMovementEntity): Long

    @Insert
    suspend fun insertAll(items: List<StockMovementEntity>)

    @Delete
    suspend fun delete(item: StockMovementEntity)

    @Query("DELETE FROM stock_movements")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM stock_movements WHERE materialId = :materialId")
    suspend fun countForMaterial(materialId: Long): Int
}

@Dao
interface ProductDao {
    @Query("SELECT COUNT(*) FROM products WHERE madeMaterialId = :materialId")
    suspend fun countMaking(materialId: Long): Int

    @Query("SELECT * FROM products WHERE isActive = 1 ORDER BY codeNo")
    fun observeActive(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products ORDER BY codeNo")
    suspend fun getAll(): List<ProductEntity>

    @Query("SELECT * FROM products WHERE id = :id")
    suspend fun get(id: Long): ProductEntity?

    @Query("SELECT COALESCE(MAX(codeNo), 0) FROM products")
    suspend fun maxCode(): Int

    @Insert
    suspend fun insert(item: ProductEntity): Long

    @Insert
    suspend fun insertAll(items: List<ProductEntity>): List<Long>

    @Update
    suspend fun update(item: ProductEntity)

    @Query("DELETE FROM products")
    suspend fun clear()

    @Query("DELETE FROM products WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface BomDao {
    @Query("SELECT * FROM product_bom ORDER BY productId, sortOrder")
    fun observeAll(): Flow<List<ProductBomEntity>>

    @Query("SELECT * FROM product_bom WHERE productId = :productId ORDER BY sortOrder")
    suspend fun forProduct(productId: Long): List<ProductBomEntity>

    @Query("SELECT * FROM product_bom")
    suspend fun getAll(): List<ProductBomEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ProductBomEntity>)

    @Query("DELETE FROM product_bom WHERE productId = :productId")
    suspend fun deleteForProduct(productId: Long)

    @Query("DELETE FROM product_bom")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM product_bom WHERE materialId = :materialId")
    suspend fun countForMaterial(materialId: Long): Int
}

@Dao
interface ProductionDao {
    @Query("SELECT * FROM daily_production WHERE workDate LIKE :prefix || '%' ORDER BY workDate")
    fun observeMonth(prefix: String): Flow<List<DailyProductionEntity>>

    @Query("SELECT * FROM daily_production WHERE workDate LIKE :prefix || '%'")
    suspend fun forMonth(prefix: String): List<DailyProductionEntity>

    @Query("SELECT * FROM daily_production")
    suspend fun getAll(): List<DailyProductionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: DailyProductionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<DailyProductionEntity>)

    @Query("DELETE FROM daily_production WHERE productId = :productId AND workDate = :workDate")
    suspend fun delete(productId: Long, workDate: String)

    @Query("DELETE FROM daily_production")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM daily_production WHERE productId = :productId")
    suspend fun countForProduct(productId: Long): Int
}

@Dao
interface ProductPlanDao {
    @Query("SELECT * FROM product_plans WHERE yearMonth = :yearMonth")
    suspend fun forMonth(yearMonth: String): List<ProductPlanEntity>

    @Query("SELECT * FROM product_plans WHERE yearMonth = :yearMonth")
    fun observeMonth(yearMonth: String): Flow<List<ProductPlanEntity>>

    @Query("SELECT * FROM product_plans")
    suspend fun getAll(): List<ProductPlanEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ProductPlanEntity)

    @Query("DELETE FROM product_plans")
    suspend fun clear()

    @Query("DELETE FROM product_plans WHERE productId = :productId")
    suspend fun deleteForProduct(productId: Long)
}

@Dao
interface FinishedDao {
    @Query("SELECT * FROM finished_goods WHERE isActive = 1 ORDER BY codeNo")
    fun observeActive(): Flow<List<FinishedGoodEntity>>

    @Query("SELECT * FROM finished_goods ORDER BY codeNo")
    suspend fun getAll(): List<FinishedGoodEntity>

    @Query("SELECT COALESCE(MAX(codeNo), 0) FROM finished_goods")
    suspend fun maxCode(): Int

    @Insert
    suspend fun insert(item: FinishedGoodEntity): Long

    @Insert
    suspend fun insertAll(items: List<FinishedGoodEntity>): List<Long>

    @Update
    suspend fun update(item: FinishedGoodEntity)

    @Query("DELETE FROM finished_goods")
    suspend fun clear()

    @Query("DELETE FROM finished_goods WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CompositionDao {
    @Query("SELECT * FROM finished_composition ORDER BY finishedGoodId, sortOrder")
    fun observeAll(): Flow<List<FinishedCompositionEntity>>

    @Query("SELECT * FROM finished_composition")
    suspend fun getAll(): List<FinishedCompositionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<FinishedCompositionEntity>)

    @Query("DELETE FROM finished_composition WHERE finishedGoodId = :finishedId")
    suspend fun deleteForFinished(finishedId: Long)

    @Query("DELETE FROM finished_composition")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM finished_composition WHERE productId = :productId")
    suspend fun countForProduct(productId: Long): Int
}

@Dao
interface MonthlyPlanDao {
    @Query("SELECT * FROM monthly_plans WHERE yearMonth = :yearMonth")
    fun observeMonth(yearMonth: String): Flow<List<MonthlyPlanEntity>>

    @Query("SELECT * FROM monthly_plans WHERE yearMonth = :yearMonth")
    suspend fun forMonth(yearMonth: String): List<MonthlyPlanEntity>

    @Query("SELECT * FROM monthly_plans")
    suspend fun getAll(): List<MonthlyPlanEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: MonthlyPlanEntity)

    @Query("DELETE FROM monthly_plans")
    suspend fun clear()

    @Query("DELETE FROM monthly_plans WHERE finishedGoodId = :finishedId")
    suspend fun deleteForFinished(finishedId: Long)
}

@Dao
interface ProductOpeningDao {
    @Query("SELECT * FROM product_openings WHERE yearMonth = :yearMonth")
    fun observeMonth(yearMonth: String): Flow<List<ProductOpeningEntity>>

    @Query("SELECT * FROM product_openings WHERE yearMonth = :yearMonth")
    suspend fun forMonth(yearMonth: String): List<ProductOpeningEntity>

    @Query("SELECT * FROM product_openings")
    suspend fun getAll(): List<ProductOpeningEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ProductOpeningEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ProductOpeningEntity>)

    @Query("DELETE FROM product_openings WHERE productId = :productId")
    suspend fun deleteForProduct(productId: Long)
}

@Dao
interface FinishedProductionDao {
    @Query("SELECT * FROM finished_production WHERE workDate LIKE :prefix || '%' ORDER BY workDate")
    fun observeMonth(prefix: String): Flow<List<FinishedProductionEntity>>

    @Query("SELECT * FROM finished_production WHERE workDate LIKE :prefix || '%'")
    suspend fun forMonth(prefix: String): List<FinishedProductionEntity>

    @Query("SELECT * FROM finished_production")
    suspend fun getAll(): List<FinishedProductionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: FinishedProductionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<FinishedProductionEntity>)

    @Query("DELETE FROM finished_production WHERE finishedGoodId = :finishedId AND workDate = :workDate")
    suspend fun delete(finishedId: Long, workDate: String)

    @Query("SELECT COUNT(*) FROM finished_production WHERE finishedGoodId = :finishedId")
    suspend fun countForFinished(finishedId: Long): Int
}

@Dao
interface SequenceShipmentDao {
    @Query("SELECT * FROM sequence_shipments WHERE workDate LIKE :prefix || '%' ORDER BY workDate")
    fun observeMonth(prefix: String): Flow<List<SequenceShipmentEntity>>

    @Query("SELECT * FROM sequence_shipments WHERE workDate LIKE :prefix || '%'")
    suspend fun forMonth(prefix: String): List<SequenceShipmentEntity>

    @Query("SELECT * FROM sequence_shipments")
    suspend fun getAll(): List<SequenceShipmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SequenceShipmentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SequenceShipmentEntity>)

    @Query("DELETE FROM sequence_shipments WHERE productId = :productId AND workDate = :workDate")
    suspend fun delete(productId: Long, workDate: String)

    @Query("DELETE FROM sequence_shipments WHERE productId = :productId")
    suspend fun deleteForProduct(productId: Long)

    @Query("SELECT COUNT(*) FROM sequence_shipments WHERE productId = :productId")
    suspend fun countForProduct(productId: Long): Int
}

@Dao
interface SequenceScrapDao {
    @Query("SELECT * FROM sequence_scraps WHERE workDate LIKE :prefix || '%' ORDER BY workDate")
    fun observeMonth(prefix: String): Flow<List<SequenceScrapEntity>>

    @Query("SELECT * FROM sequence_scraps WHERE workDate LIKE :prefix || '%'")
    suspend fun forMonth(prefix: String): List<SequenceScrapEntity>

    @Query("SELECT * FROM sequence_scraps")
    suspend fun getAll(): List<SequenceScrapEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SequenceScrapEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SequenceScrapEntity>)

    @Query("DELETE FROM sequence_scraps WHERE productId = :productId AND workDate = :workDate")
    suspend fun delete(productId: Long, workDate: String)

    @Query("DELETE FROM sequence_scraps WHERE productId = :productId")
    suspend fun deleteForProduct(productId: Long)

    @Query("SELECT COUNT(*) FROM sequence_scraps WHERE productId = :productId")
    suspend fun countForProduct(productId: Long): Int
}

@Dao
interface SupportDao {
    @Query("SELECT * FROM finished_support ORDER BY finishedGoodId, sortOrder")
    fun observeAll(): Flow<List<FinishedSupportEntity>>

    @Query("SELECT * FROM finished_support")
    suspend fun getAll(): List<FinishedSupportEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<FinishedSupportEntity>)

    @Query("DELETE FROM finished_support WHERE finishedGoodId = :finishedId")
    suspend fun deleteForFinished(finishedId: Long)

    @Query("DELETE FROM finished_support")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM finished_support WHERE productId = :productId")
    suspend fun countForProduct(productId: Long): Int
}

@Dao
interface SequencePlaceDao {
    @Query("SELECT * FROM sequence_places ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<SequencePlaceEntity>>

    @Query("SELECT * FROM sequence_places ORDER BY sortOrder, name")
    suspend fun getAll(): List<SequencePlaceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SequencePlaceEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SequencePlaceEntity>)

    @Query("DELETE FROM sequence_places WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COUNT(*) FROM sequence_places WHERE name = :name AND id != :exceptId")
    suspend fun countName(name: String, exceptId: Long): Int
}

@Dao
interface SequenceDayDao {
    @Query("SELECT * FROM sequence_days WHERE workDate LIKE :prefix || '%' ORDER BY workDate")
    fun observeMonth(prefix: String): Flow<List<SequenceDayEntity>>

    @Query("SELECT * FROM sequence_days WHERE workDate LIKE :prefix || '%'")
    suspend fun forMonth(prefix: String): List<SequenceDayEntity>

    @Query("SELECT * FROM sequence_days")
    suspend fun getAll(): List<SequenceDayEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SequenceDayEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SequenceDayEntity>)

    @Query("DELETE FROM sequence_days WHERE placeId = :placeId AND productId = :productId AND workDate = :workDate")
    suspend fun delete(placeId: Long, productId: Long, workDate: String)

    @Query("DELETE FROM sequence_days WHERE productId = :productId")
    suspend fun deleteForProduct(productId: Long)

    @Query("SELECT COUNT(*) FROM sequence_days WHERE productId = :productId")
    suspend fun countForProduct(productId: Long): Int

    @Query("SELECT COUNT(*) FROM sequence_days WHERE placeId = :placeId")
    suspend fun countForPlace(placeId: Long): Int
}

@Dao
interface SequencePlaceOpeningDao {
    @Query("SELECT * FROM sequence_place_openings WHERE yearMonth = :yearMonth")
    fun observeMonth(yearMonth: String): Flow<List<SequencePlaceOpeningEntity>>

    @Query("SELECT * FROM sequence_place_openings WHERE yearMonth = :yearMonth")
    suspend fun forMonth(yearMonth: String): List<SequencePlaceOpeningEntity>

    @Query("SELECT * FROM sequence_place_openings")
    suspend fun getAll(): List<SequencePlaceOpeningEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SequencePlaceOpeningEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SequencePlaceOpeningEntity>)

    @Query("DELETE FROM sequence_place_openings WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM sequence_place_openings WHERE productId = :productId")
    suspend fun deleteForProduct(productId: Long)

    /** 마감하면 안 쓰는 서열장에도 0인 행이 생긴다. 0은 재고가 있는 것으로 세지 않는다. */
    @Query("SELECT COUNT(*) FROM sequence_place_openings WHERE placeId = :placeId AND qty != 0")
    suspend fun countForPlace(placeId: Long): Int

    @Query("DELETE FROM sequence_place_openings WHERE placeId = :placeId")
    suspend fun deleteForPlace(placeId: Long)
}

@Dao
interface SequencePlaceLimitDao {
    @Query("SELECT * FROM sequence_place_limits")
    fun observeAll(): Flow<List<SequencePlaceLimitEntity>>

    @Query("SELECT * FROM sequence_place_limits")
    suspend fun getAll(): List<SequencePlaceLimitEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SequencePlaceLimitEntity>)

    @Query("DELETE FROM sequence_place_limits WHERE placeId = :placeId AND productId = :productId")
    suspend fun delete(placeId: Long, productId: Long)

    @Query("DELETE FROM sequence_place_limits WHERE productId = :productId")
    suspend fun deleteForProduct(productId: Long)

    @Query("DELETE FROM sequence_place_limits WHERE placeId = :placeId")
    suspend fun deleteForPlace(placeId: Long)
}

@Dao
interface MonthCloseDao {
    @Query("SELECT * FROM month_closes ORDER BY yearMonth DESC")
    fun observeAll(): Flow<List<MonthCloseEntity>>

    @Query("SELECT * FROM month_closes WHERE yearMonth = :yearMonth")
    suspend fun get(yearMonth: String): MonthCloseEntity?

    @Query("SELECT * FROM month_closes")
    suspend fun getAll(): List<MonthCloseEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: MonthCloseEntity)

    @Query("DELETE FROM month_closes WHERE yearMonth = :yearMonth")
    suspend fun delete(yearMonth: String)

    @Query("DELETE FROM month_closes")
    suspend fun clear()
}
