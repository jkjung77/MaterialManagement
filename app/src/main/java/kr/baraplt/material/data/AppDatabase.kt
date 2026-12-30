package kr.baraplt.material.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import kr.baraplt.material.domain.WorkspaceId
import kr.baraplt.material.data.dao.BomDao
import kr.baraplt.material.data.dao.CompositionDao
import kr.baraplt.material.data.dao.FinishedDao
import kr.baraplt.material.data.dao.MaterialDao
import kr.baraplt.material.data.dao.MonthCloseDao
import kr.baraplt.material.data.dao.MonthlyPlanDao
import kr.baraplt.material.data.dao.MovementDao
import kr.baraplt.material.data.dao.OpeningStockDao
import kr.baraplt.material.data.dao.ProductDao
import kr.baraplt.material.data.dao.ProductPlanDao
import kr.baraplt.material.data.dao.ProductionDao
import kr.baraplt.material.data.dao.FinishedProductionDao
import kr.baraplt.material.data.dao.ProductOpeningDao
import kr.baraplt.material.data.dao.SequenceShipmentDao
import kr.baraplt.material.data.dao.SequenceScrapDao
import kr.baraplt.material.data.dao.SequencePlaceDao
import kr.baraplt.material.data.dao.SequenceDayDao
import kr.baraplt.material.data.dao.SequencePlaceLimitDao
import kr.baraplt.material.data.dao.SequencePlaceOpeningDao
import kr.baraplt.material.data.dao.SupportDao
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
import kr.baraplt.material.data.entity.StockMovementEntity
import kr.baraplt.material.data.entity.SequenceShipmentEntity
import kr.baraplt.material.data.entity.SequenceScrapEntity
import kr.baraplt.material.data.entity.SequencePlaceEntity
import kr.baraplt.material.data.entity.SequenceDayEntity
import kr.baraplt.material.data.entity.SequencePlaceLimitEntity
import kr.baraplt.material.data.entity.SequencePlaceOpeningEntity
import kr.baraplt.material.data.entity.FinishedSupportEntity

@Database(
    entities = [
        MaterialEntity::class,
        OpeningStockEntity::class,
        StockMovementEntity::class,
        ProductEntity::class,
        ProductBomEntity::class,
        DailyProductionEntity::class,
        ProductPlanEntity::class,
        FinishedGoodEntity::class,
        FinishedCompositionEntity::class,
        MonthlyPlanEntity::class,
        MonthCloseEntity::class,
        ProductOpeningEntity::class,
        FinishedProductionEntity::class,
        SequenceShipmentEntity::class,
        SequenceScrapEntity::class,
        FinishedSupportEntity::class,
        SequencePlaceEntity::class,
        SequenceDayEntity::class,
        SequencePlaceOpeningEntity::class,
        SequencePlaceLimitEntity::class
    ],
    version = 10,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun materials(): MaterialDao
    abstract fun openings(): OpeningStockDao
    abstract fun movements(): MovementDao
    abstract fun products(): ProductDao
    abstract fun bom(): BomDao
    abstract fun production(): ProductionDao
    abstract fun productPlans(): ProductPlanDao
    abstract fun finished(): FinishedDao
    abstract fun composition(): CompositionDao
    abstract fun monthlyPlans(): MonthlyPlanDao
    abstract fun closes(): MonthCloseDao
    abstract fun productOpenings(): ProductOpeningDao
    abstract fun finishedProduction(): FinishedProductionDao
    abstract fun sequenceShipments(): SequenceShipmentDao
    abstract fun sequenceScraps(): SequenceScrapDao
    abstract fun sequencePlaces(): SequencePlaceDao
    abstract fun sequenceDays(): SequenceDayDao
    abstract fun sequencePlaceOpenings(): SequencePlaceOpeningDao
    abstract fun sequencePlaceLimits(): SequencePlaceLimitDao
    abstract fun support(): SupportDao

    companion object {
        fun create(context: Context, workspaceId: String): AppDatabase {
            val fileName = resolveFileName(context, workspaceId)
            return Room.databaseBuilder(context, AppDatabase::class.java, fileName)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
                .fallbackToDestructiveMigration()
                .build()
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sequence_place_limits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`placeId` INTEGER NOT NULL, `productId` INTEGER NOT NULL, `qty` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_sequence_place_limits_placeId_productId` " +
                        "ON `sequence_place_limits` (`placeId`, `productId`)"
                )
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN madeMaterialId INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE products ADD COLUMN madeFrom TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE finished_goods ADD COLUMN barcode TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE finished_composition ADD COLUMN placeId INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sequence_days ADD COLUMN releaseQty INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sequence_places` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `isActive` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_sequence_places_name` ON `sequence_places` (`name`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sequence_days` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`placeId` INTEGER NOT NULL, `productId` INTEGER NOT NULL, `workDate` TEXT NOT NULL, " +
                        "`inbound` INTEGER NOT NULL, `supportQty` INTEGER NOT NULL, `defect` INTEGER NOT NULL, " +
                        "`note` TEXT NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_sequence_days_placeId_productId_workDate` " +
                        "ON `sequence_days` (`placeId`, `productId`, `workDate`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sequence_place_openings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`placeId` INTEGER NOT NULL, `productId` INTEGER NOT NULL, `yearMonth` TEXT NOT NULL, " +
                        "`qty` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_sequence_place_openings_placeId_productId_yearMonth` " +
                        "ON `sequence_place_openings` (`placeId`, `productId`, `yearMonth`)"
                )
                db.execSQL(
                    "INSERT INTO sequence_places (name, sortOrder, isActive) " +
                        "SELECT '서열', 0, 1 WHERE EXISTS (SELECT 1 FROM sequence_shipments) " +
                        "OR EXISTS (SELECT 1 FROM sequence_scraps) " +
                        "OR EXISTS (SELECT 1 FROM product_openings WHERE sequenceQty != 0)"
                )
                db.execSQL(
                    "INSERT INTO sequence_days (placeId, productId, workDate, inbound, supportQty, defect, note) " +
                        "SELECT p.id, s.productId, s.workDate, s.qty, 0, IFNULL(c.qty, 0), IFNULL(c.note, '') " +
                        "FROM sequence_shipments s JOIN sequence_places p ON p.name = '서열' " +
                        "LEFT JOIN sequence_scraps c ON c.productId = s.productId AND c.workDate = s.workDate"
                )
                db.execSQL(
                    "INSERT INTO sequence_days (placeId, productId, workDate, inbound, supportQty, defect, note) " +
                        "SELECT p.id, c.productId, c.workDate, 0, 0, c.qty, c.note " +
                        "FROM sequence_scraps c JOIN sequence_places p ON p.name = '서열' " +
                        "WHERE NOT EXISTS (SELECT 1 FROM sequence_shipments s " +
                        "WHERE s.productId = c.productId AND s.workDate = c.workDate)"
                )
                db.execSQL(
                    "INSERT INTO sequence_place_openings (placeId, productId, yearMonth, qty) " +
                        "SELECT p.id, o.productId, o.yearMonth, o.sequenceQty " +
                        "FROM product_openings o JOIN sequence_places p ON p.name = '서열' WHERE o.sequenceQty != 0"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE product_openings ADD COLUMN sequenceQty INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sequence_shipments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`productId` INTEGER NOT NULL, `workDate` TEXT NOT NULL, `qty` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_sequence_shipments_productId_workDate` " +
                        "ON `sequence_shipments` (`productId`, `workDate`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sequence_scraps` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`productId` INTEGER NOT NULL, `workDate` TEXT NOT NULL, `qty` INTEGER NOT NULL, " +
                        "`note` TEXT NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_sequence_scraps_productId_workDate` " +
                        "ON `sequence_scraps` (`productId`, `workDate`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `finished_support` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`finishedGoodId` INTEGER NOT NULL, `productId` INTEGER NOT NULL, " +
                        "`sortOrder` INTEGER NOT NULL, `qty` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_finished_support_finishedGoodId_productId` " +
                        "ON `finished_support` (`finishedGoodId`, `productId`)"
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN safetyStock INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE finished_composition ADD COLUMN qty INTEGER NOT NULL DEFAULT 1")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `product_openings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`productId` INTEGER NOT NULL, `yearMonth` TEXT NOT NULL, `qty` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_product_openings_productId_yearMonth` " +
                        "ON `product_openings` (`productId`, `yearMonth`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `finished_production` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`finishedGoodId` INTEGER NOT NULL, `workDate` TEXT NOT NULL, `qty` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_finished_production_finishedGoodId_workDate` " +
                        "ON `finished_production` (`finishedGoodId`, `workDate`)"
                )
            }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE materials ADD COLUMN barcode TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE products ADD COLUMN barcode TEXT NOT NULL DEFAULT ''")
            }
        }

        internal fun resolveFileName(context: Context, workspaceId: String): String {
            val named = WorkspaceId.dbFileName(workspaceId)
            val namedFile = context.getDatabasePath(named)
            val legacy = context.getDatabasePath("material.db")
            if (!namedFile.exists() && legacy.exists()) {
                renameDb(legacy, namedFile)
            }
            return named
        }

        private fun renameDb(from: File, to: File) {
            from.renameTo(to)
            File(from.path + "-wal").takeIf { it.exists() }?.renameTo(File(to.path + "-wal"))
            File(from.path + "-shm").takeIf { it.exists() }?.renameTo(File(to.path + "-shm"))
        }
    }
}
