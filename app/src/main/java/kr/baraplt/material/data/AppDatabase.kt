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
        FinishedSupportEntity::class
    ],
    version = 4,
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
    abstract fun support(): SupportDao

    companion object {
        fun create(context: Context, workspaceId: String): AppDatabase {
            val fileName = resolveFileName(context, workspaceId)
            return Room.databaseBuilder(context, AppDatabase::class.java, fileName)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .fallbackToDestructiveMigration()
                .build()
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
