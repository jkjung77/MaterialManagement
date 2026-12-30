package kr.baraplt.material.data.repo

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kr.baraplt.material.data.AppDatabase
import kr.baraplt.material.data.SeedData
import kr.baraplt.material.data.entity.DailyProductionEntity
import kr.baraplt.material.data.entity.FinishedCompositionEntity
import kr.baraplt.material.data.entity.FinishedGoodEntity
import kr.baraplt.material.data.entity.FinishedProductionEntity
import kr.baraplt.material.data.entity.ProductOpeningEntity
import kr.baraplt.material.data.entity.SequenceShipmentEntity
import kr.baraplt.material.data.entity.SequenceScrapEntity
import kr.baraplt.material.data.entity.SequencePlaceEntity
import kr.baraplt.material.data.entity.SequenceDayEntity
import kr.baraplt.material.data.entity.SequencePlaceLimitEntity
import kr.baraplt.material.data.entity.SequencePlaceOpeningEntity
import kr.baraplt.material.data.entity.FinishedSupportEntity
import kr.baraplt.material.data.entity.MaterialEntity
import kr.baraplt.material.data.entity.MonthCloseEntity
import kr.baraplt.material.data.entity.MonthlyPlanEntity
import kr.baraplt.material.data.entity.OpeningStockEntity
import kr.baraplt.material.data.entity.ProductBomEntity
import kr.baraplt.material.data.entity.ProductEntity
import kr.baraplt.material.data.entity.ProductPlanEntity
import kr.baraplt.material.data.entity.StockMovementEntity
import kr.baraplt.material.data.sync.MasterEdits
import kr.baraplt.material.domain.CodeNo
import kr.baraplt.material.domain.BomImport
import kr.baraplt.material.domain.BomLine
import kr.baraplt.material.domain.FinishedSnapshot
import kr.baraplt.material.domain.FinishedPlanRollup
import kr.baraplt.material.domain.DatedQty
import kr.baraplt.material.domain.MadeMaterial
import kr.baraplt.material.domain.MaterialDeletePolicy
import kr.baraplt.material.domain.ProductDeletePolicy
import kr.baraplt.material.domain.MaterialSnapshot
import kr.baraplt.material.domain.MonthReport
import kr.baraplt.material.domain.MovementType
import kr.baraplt.material.domain.PlaceMove
import kr.baraplt.material.domain.ProductSnapshot
import kr.baraplt.material.domain.RequiredMaterial
import kr.baraplt.material.domain.StockCalculator
import kr.baraplt.material.domain.YearMonthKey

class AppRepository(private val db: AppDatabase) {

    fun observeMaterials() = db.materials().observeActive()
    fun observeProducts() = db.products().observeActive()
    fun observeFinished() = db.finished().observeActive()
    fun observeBom() = db.bom().observeAll()
    fun observeComposition() = db.composition().observeAll()
    fun observeMovements() = db.movements().observeAll()
    fun observeMonthMovements(month: YearMonthKey) = db.movements().observeMonth(month.value)
    fun observeProduction(month: YearMonthKey) = db.production().observeMonth(month.value)
    fun observeCloses() = db.closes().observeAll()
    fun observeFinishedPlans(month: YearMonthKey) = db.monthlyPlans().observeMonth(month.value)
    fun observeFinishedOutput(month: YearMonthKey) = db.finishedProduction().observeMonth(month.value)
    fun observeProductOpenings(month: YearMonthKey) = db.productOpenings().observeMonth(month.value)
    fun observeOpenings(month: YearMonthKey) = db.openings().observeMonth(month.value)
    fun observeProductPlans(month: YearMonthKey) = db.productPlans().observeMonth(month.value)
    fun observeSequenceShipments(month: YearMonthKey) = db.sequenceShipments().observeMonth(month.value)
    fun observeSequenceScraps(month: YearMonthKey) = db.sequenceScraps().observeMonth(month.value)
    fun observeSequencePlaces() = db.sequencePlaces().observeAll()
    fun observeSequenceDays(month: YearMonthKey) = db.sequenceDays().observeMonth(month.value)
    fun observeSequencePlaceOpenings(month: YearMonthKey) = db.sequencePlaceOpenings().observeMonth(month.value)
    fun observeSequencePlaceLimits() = db.sequencePlaceLimits().observeAll()
    fun observeSupport() = db.support().observeAll()

    suspend fun buildWorkspace(month: YearMonthKey): Workspace {
        val materials = db.materials().getAll().filter { it.isActive }
        val products = db.products().getAll().filter { it.isActive }
        val finished = db.finished().getAll().filter { it.isActive }
        val bom = db.bom().getAll()
        val comps = db.composition().getAll()
        val prod = db.production().forMonth(month.value)
        val moves = db.movements().forMonth(month.value)
        val openings = db.openings().forMonth(month.value)
        val productPlans = db.productPlans().forMonth(month.value)
        val finishedPlans = db.monthlyPlans().forMonth(month.value)
        val productOpenings = db.productOpenings().forMonth(month.value)
        val finishedOutput = db.finishedProduction().forMonth(month.value)
        val support = db.support().getAll()
        val sequenceShipments = db.sequenceShipments().forMonth(month.value)
        val sequenceScraps = db.sequenceScraps().forMonth(month.value)
        val sequencePlaces = db.sequencePlaces().getAll()
        val sequenceDays = db.sequenceDays().forMonth(month.value)
        val placeOpenings = db.sequencePlaceOpenings().forMonth(month.value)
        val closed = db.closes().get(month.value) != null
        return assemble(
            month, materials, products, finished, bom, comps,
            prod, moves, openings, productPlans, finishedPlans, closed,
            productOpenings, finishedOutput, support, sequenceShipments, sequenceScraps,
            sequencePlaces, sequenceDays, placeOpenings, db.sequencePlaceLimits().getAll()
        )
    }

    private fun assemble(
        month: YearMonthKey,
        materials: List<MaterialEntity>,
        products: List<ProductEntity>,
        finished: List<FinishedGoodEntity>,
        bom: List<ProductBomEntity>,
        comps: List<FinishedCompositionEntity>,
        production: List<DailyProductionEntity>,
        movements: List<StockMovementEntity>,
        openings: List<OpeningStockEntity>,
        productPlans: List<ProductPlanEntity>,
        finishedPlans: List<MonthlyPlanEntity>,
        closed: Boolean,
        productOpenings: List<ProductOpeningEntity>,
        finishedOutput: List<FinishedProductionEntity>,
        support: List<FinishedSupportEntity> = emptyList(),
        sequenceShipments: List<SequenceShipmentEntity> = emptyList(),
        sequenceScraps: List<SequenceScrapEntity> = emptyList(),
        sequencePlaces: List<SequencePlaceEntity> = emptyList(),
        sequenceDays: List<SequenceDayEntity> = emptyList(),
        placeOpenings: List<SequencePlaceOpeningEntity> = emptyList(),
        placeLimits: List<SequencePlaceLimitEntity> = emptyList()
    ): Workspace {
        val openingMap = openings.associate { it.materialId to it.qty }
        val producedByProduct = production.groupBy { it.productId }.mapValues { e -> e.value.sumOf { it.qty } }
        val compByFinished = comps.groupBy { it.finishedGoodId }.mapValues { e -> e.value.sortedBy { it.sortOrder } }
        val supportByFinished = support.groupBy { it.finishedGoodId }.mapValues { e -> e.value.sortedBy { it.sortOrder } }
        val finishedMade = finishedOutput.groupBy { it.finishedGoodId }.mapValues { e -> e.value.sumOf { it.qty } }
        val supportUsed = StockCalculator.productsUsedByFinished(
            finishedMade,
            supportByFinished.mapValues { e -> e.value.map { it.productId to it.qty } }
        )
        val compositionUsed = StockCalculator.productsUsedByFinished(
            finishedMade,
            compByFinished.mapValues { e -> e.value.map { it.productId to it.qty } }
        )
        val places = sequencePlaces.filter { it.isActive }.sortedWith(compareBy({ it.sortOrder }, { it.name }))
        val usePlaces = places.isNotEmpty() || sequenceDays.isNotEmpty() || placeOpenings.isNotEmpty()
        val usedByFinished = if (usePlaces) {
            compositionUsed
        } else {
            StockCalculator.addCounts(compositionUsed, supportUsed)
        }
        val shippedByProduct = if (usePlaces) {
            sequenceDays.groupBy { it.productId }.mapValues { e -> e.value.sumOf { it.inbound } }
        } else {
            sequenceShipments.groupBy { it.productId }.mapValues { e -> e.value.sumOf { it.qty } }
        }
        val scrapByProduct = if (usePlaces) {
            sequenceDays.groupBy { it.productId }.mapValues { e -> e.value.sumOf { it.defect } }
        } else {
            sequenceScraps.groupBy { it.productId }.mapValues { e -> e.value.sumOf { it.qty } }
        }
        val productOpeningMap = productOpenings.associate { it.productId to it.qty }
        val sequenceOpeningMap = productOpenings.associate { it.productId to it.sequenceQty }
        val openingByPlace = placeOpenings.associate { (it.placeId to it.productId) to it.qty }
        val limitByPlace = placeLimits.associate { (it.placeId to it.productId) to it.qty }
        val bomByProduct = bom.groupBy { it.productId }
        val usage = StockCalculator.explodeUsage(
            producedByProduct,
            bomByProduct.mapValues { e -> e.value.map { it.materialId to it.usQty } }
        )
        val movesByMaterial = movements.groupBy { it.materialId }
        val materialIds = materials.map { it.id }.toHashSet()
        val makerOf = products.filter { it.madeMaterialId in materialIds && it.madeFrom.isNotBlank() }
        val inflow = MadeMaterial.inflow(
            makerOf.map { MadeMaterial.Link(it.id, it.madeMaterialId, it.madeFrom) },
            production.map { DatedQty(it.productId, it.workDate, it.qty) }
        )
        val madeByMaterial = inflow.groupBy { it.materialId }.mapValues { e -> e.value.sumOf { it.qty } }
        val madeByProduct = inflow.groupBy { it.productId }.mapValues { e -> e.value.sumOf { it.qty } }
        val makersByMaterial = makerOf.groupBy({ it.madeMaterialId }, { "NO.${it.codeNo} ${it.name}" })
        val materialSnaps = materials.map { m ->
            val monthMoves = movesByMaterial[m.id].orEmpty()
            fun sum(type: MovementType) = monthMoves.filter { it.type == type.name }.sumOf { it.qty }
            val inboundMoves = monthMoves.filter { it.type == MovementType.INBOUND.name }
            val scrapMoves = monthMoves.filter { it.type == MovementType.SCRAP.name }
            MaterialSnapshot(
                id = m.id,
                codeNo = m.codeNo,
                name = m.name,
                unit = m.unit,
                packUnit = m.packUnit,
                unitPrice = m.unitPrice,
                safetyStock = m.safetyStock,
                leadTimeDays = m.leadTimeDays,
                barcode = m.barcode,
                opening = openingMap[m.id] ?: 0.0,
                inbound = sum(MovementType.INBOUND),
                outbound = sum(MovementType.OUTBOUND),
                scrap = sum(MovementType.SCRAP),
                adjust = sum(MovementType.ADJUST),
                usage = usage[m.id] ?: 0.0,
                purchaseAmount = inboundMoves.sumOf { it.qty * it.unitPrice },
                scrapCost = scrapMoves.sumOf { it.qty * it.unitPrice },
                made = (madeByMaterial[m.id] ?: 0).toDouble(),
                makers = makersByMaterial[m.id].orEmpty()
            )
        }
        val materialById = materials.associateBy { it.id }
        val linkedProducts = makerOf.map { it.id }.toHashSet()
        val daysByProduct = sequenceDays.groupBy { it.productId }
        val compsByProduct = comps.groupBy { it.productId }
        val productPlanOf = productPlans.associate { it.productId to it.qty }
        val finishedPlanOf = finishedPlans.associate { it.finishedGoodId to it.qty }
        val productSnaps = products.map { p ->
            val lines = bomByProduct[p.id].orEmpty().sortedBy { it.sortOrder }.mapNotNull { line ->
                val mat = materialById[line.materialId] ?: return@mapNotNull null
                BomLine(mat.id, mat.codeNo, mat.name, mat.unit, mat.unitPrice, line.usQty)
            }
            val (placeLines, folded) = if (!usePlaces) {
                emptyList<kr.baraplt.material.domain.PlaceStockLine>() to 0
            } else {
                val rows = daysByProduct[p.id].orEmpty()
                val moves = places.map { place ->
                    val mine = rows.filter { it.placeId == place.id }
                    PlaceMove(
                        placeId = place.id,
                        name = place.name,
                        opening = openingByPlace[place.id to p.id] ?: 0,
                        inbound = mine.sumOf { it.inbound },
                        support = mine.sumOf { it.supportQty },
                        defect = mine.sumOf { it.defect },
                        release = mine.sumOf { it.releaseQty },
                        limit = limitByPlace[place.id to p.id]
                    )
                }
                val assigned = mutableMapOf<Long, Int>()
                var unassigned = 0
                compsByProduct[p.id].orEmpty().forEach { line ->
                    val made = finishedMade[line.finishedGoodId] ?: 0
                    val use = made * line.qty.coerceAtLeast(1)
                    if (use == 0) return@forEach
                    if (line.placeId != 0L && places.any { it.id == line.placeId }) {
                        assigned[line.placeId] = (assigned[line.placeId] ?: 0) + use
                    } else {
                        unassigned += use
                    }
                }
                StockCalculator.allocateFinished(moves, unassigned, assigned)
            }
            ProductSnapshot(
                id = p.id,
                codeNo = p.codeNo,
                name = p.name,
                sellPrice = p.sellPrice,
                barcode = p.barcode,
                bom = lines,
                monthPlan = productPlanOf[p.id] ?: 0,
                produced = producedByProduct[p.id] ?: 0,
                safetyStock = p.safetyStock,
                opening = productOpeningMap[p.id] ?: 0,
                consumed = usedByFinished[p.id] ?: 0,
                supportUse = supportUsed[p.id] ?: 0,
                shipped = shippedByProduct[p.id] ?: 0,
                sequenceOpening = if (usePlaces) placeLines.sumOf { it.opening } else sequenceOpeningMap[p.id] ?: 0,
                sequenceScrap = scrapByProduct[p.id] ?: 0,
                places = placeLines,
                foldedFinished = folded,
                released = placeLines.sumOf { it.release },
                madeMaterialId = if (p.id in linkedProducts) p.madeMaterialId else 0,
                madeFrom = if (p.id in linkedProducts) p.madeFrom else "",
                toMaterial = madeByProduct[p.id] ?: 0
            )
        }
        val productById = productSnaps.associateBy { it.id }
        val placeNameOf = places.associate { it.id to it.name }
        val finishedSnaps = finished.map { f ->
            val lines = compByFinished[f.id].orEmpty()
            val ids = lines.map { it.productId }
            val names = lines.map { line ->
                val base = productById[line.productId]?.name ?: "?"
                val placeName = placeNameOf[line.placeId]
                if (placeName.isNullOrBlank()) base else "$base · $placeName"
            }
            val cost = lines.sumOf { (productById[it.productId]?.materialCost ?: 0.0) * it.qty.coerceAtLeast(1) }
            val supportLines = supportByFinished[f.id].orEmpty()
            val supportIds = supportLines.map { it.productId }
            val made = finishedMade[f.id] ?: 0
            val supportSales = supportLines.sumOf { line ->
                (productById[line.productId]?.sellPrice ?: 0.0) * line.qty.coerceAtLeast(1) * made
            }
            FinishedSnapshot(
                id = f.id,
                codeNo = f.codeNo,
                name = f.name,
                sellPrice = f.sellPrice,
                barcode = f.barcode,
                productIds = ids,
                productNames = names,
                monthPlan = finishedPlanOf[f.id] ?: 0,
                materialCost = cost,
                productQtys = lines.map { it.qty.coerceAtLeast(1) },
                placeIds = lines.map { it.placeId },
                produced = made,
                supportIds = supportIds,
                supportNames = supportIds.map { productById[it]?.name ?: "?" },
                supportQtys = supportLines.map { it.qty.coerceAtLeast(1) },
                supportSales = supportSales
            )
        }
        val refs = FinishedPlanRollup.byProduct(finishedSnaps)
        val productsWithRef = productSnaps.map { p ->
            val ref = refs[p.id]
            p.copy(finishedRefQty = ref?.qty ?: 0, finishedRefNote = ref?.sources.orEmpty())
        }
        val report = MonthReport(
            yearMonth = month,
            salesAmount = productSnaps.sumOf { it.salesAmount },
            // 자재로 들어간 생산은 그 자재를 쓰는 단품에서 한 번만 센다.
            usageAmount = productSnaps.sumOf { it.soldUsageAmount },
            purchaseAmount = materialSnaps.sumOf { it.purchaseAmount },
            scrapCost = materialSnaps.sumOf { it.scrapCost },
            producedQty = productSnaps.sumOf { it.produced },
            inboundQty = materialSnaps.sumOf { it.inbound },
            stockAmount = materialSnaps.sumOf { it.current * it.unitPrice },
            finishedSalesAmount = finishedSnaps.sumOf { it.salesAmount },
            finishedProducedQty = finishedSnaps.sumOf { it.produced },
            productStockAmount = productSnaps.sumOf { it.stockAmount },
            sequenceScrapCost = productSnaps.sumOf { it.sequenceScrapCost }
        )
        val required = StockCalculator.requiredFromPlans(
            finishedSnaps.associate { it.id to it.monthPlan },
            finishedSnaps.associate { f -> f.id to f.productIds.mapIndexed { i, pid -> pid to f.qtyAt(i) } },
            productSnaps.associate { it.id to it.bom.map { line -> line.materialId to line.usQty } },
            productSnaps.filter { it.madeMaterialId == 0L }
                .associate { it.id to StockCalculator.productShortfall(it.inhouse, it.safetyStock) },
            productSnaps.associate { it.id to it.monthPlan },
            makers = makerOf.associate { it.id to it.madeMaterialId },
            materialStock = materialSnaps.associate { it.id to it.current }
        )
        val materialsWithNeed = materialSnaps.map { m -> m.copy(planNeed = required[m.id] ?: 0.0) }
        val requiredList = materialsWithNeed.mapNotNull { m ->
            val need = m.planNeed
            if (need <= 0.0 && m.status == kr.baraplt.material.domain.StockStatus.OK) return@mapNotNull null
            val shortage = (need - m.current).coerceAtLeast(0.0)
            if (shortage <= 0.0 && m.status == kr.baraplt.material.domain.StockStatus.OK) return@mapNotNull null
            RequiredMaterial(m.id, m.codeNo, m.name, m.unit, m.current, need, shortage, m.leadTimeDays, m.makers.isNotEmpty())
        }.sortedByDescending { it.shortage }

        val productNameOf = products.associate { it.id to "NO.${it.codeNo} ${it.name}" }
        val madeRows = inflow.mapIndexed { i, line ->
            StockMovementEntity(
                id = -(i + 1L),
                materialId = line.materialId,
                type = MovementType.INBOUND.name,
                qty = line.qty.toDouble(),
                unitPrice = 0.0,
                occurredOn = line.workDate,
                note = "단품 ${productNameOf[line.productId]} 생산"
            )
        }

        return Workspace(
            month = month,
            closed = closed,
            materials = materialsWithNeed,
            products = productsWithRef,
            finished = finishedSnaps,
            production = production,
            movements = movements,
            report = report,
            required = requiredList,
            finishedOutput = finishedOutput,
            sequenceShipments = sequenceShipments,
            sequenceScraps = sequenceScraps,
            sequencePlaces = places,
            sequenceDays = sequenceDays,
            madeRows = madeRows
        )
    }

    suspend fun isClosed(month: YearMonthKey): Boolean = db.closes().get(month.value) != null

    suspend fun nextMaterialNo(): Int = (db.materials().maxCode() + 1).coerceAtMost(CodeNo.MAX)
    suspend fun nextProductNo(): Int = (db.products().maxCode() + 1).coerceAtMost(CodeNo.MAX)
    suspend fun nextFinishedNo(): Int = (db.finished().maxCode() + 1).coerceAtMost(CodeNo.MAX)

    suspend fun deleteMaterial(id: Long): String? = db.withTransaction {
        val reason = MaterialDeletePolicy.blockReason(
            db.movements().countForMaterial(id),
            db.bom().countForMaterial(id),
            db.products().countMaking(id)
        )
        if (reason != null) return@withTransaction reason
        db.openings().deleteForMaterial(id)
        db.materials().deleteById(id)
        null
    }

    /** [opened]는 수정 화면을 열었을 때의 값. 그 뒤에 바뀐 다른 칸은 지킨다. */
    suspend fun saveMaterial(item: MaterialEntity, opened: MaterialEntity? = null): Long = db.withTransaction {
        if (item.id == 0L) db.materials().insert(item) else {
            val now = db.materials().get(item.id)
            val merged = if (opened != null && now != null) EditMerge.material(opened, item, now) else item
            db.materials().update(merged.copy(updatedAt = System.currentTimeMillis()))
            item.id
        }
    }

    suspend fun deleteProduct(id: Long): String? = db.withTransaction {
        val hasPlaces = db.sequencePlaces().getAll().isNotEmpty()
        val reason = ProductDeletePolicy.blockReason(
            db.production().countForProduct(id),
            db.composition().countForProduct(id),
            db.sequenceDays().countForProduct(id) +
                if (hasPlaces) 0 else db.sequenceShipments().countForProduct(id),
            if (hasPlaces) 0 else db.sequenceScraps().countForProduct(id),
            db.support().countForProduct(id)
        )
        if (reason != null) return@withTransaction reason
        db.bom().deleteForProduct(id)
        db.productPlans().deleteForProduct(id)
        db.productOpenings().deleteForProduct(id)
        db.sequenceShipments().deleteForProduct(id)
        db.sequenceScraps().deleteForProduct(id)
        db.sequenceDays().deleteForProduct(id)
        db.sequencePlaceOpenings().deleteForProduct(id)
        db.sequencePlaceLimits().deleteForProduct(id)
        db.products().deleteById(id)
        null
    }

    suspend fun deleteFinished(id: Long): String? = db.withTransaction {
        if (db.finishedProduction().countForFinished(id) > 0) return@withTransaction "완성품 실적을 먼저 지우세요"
        db.composition().deleteForFinished(id)
        db.support().deleteForFinished(id)
        db.monthlyPlans().deleteForFinished(id)
        db.finished().deleteById(id)
        null
    }

    /** [opened]는 수정 화면을 열었을 때의 값. [bom]이 null이면 투입자재는 손대지 않은 것이라 그대로 둔다. */
    suspend fun saveProduct(item: ProductEntity, bom: List<ProductBomEntity>?, opened: ProductEntity? = null): Long = db.withTransaction {
        val id = if (item.id == 0L) db.products().insert(item) else {
            // 자재 연결은 linkMadeMaterial로만 바꾼다. 기초정보 수정이 연결을 지우지 않게 지금 값을 이어 쓴다.
            val now = db.products().get(item.id)
            val merged = if (opened != null && now != null) EditMerge.product(opened, item, now) else item
            db.products().update(
                merged.copy(
                    updatedAt = System.currentTimeMillis(),
                    madeMaterialId = now?.madeMaterialId ?: 0,
                    madeFrom = now?.madeFrom.orEmpty()
                )
            )
            item.id
        }
        if (bom != null) db.bom().deleteForProduct(id)
        if (!bom.isNullOrEmpty()) {
            db.bom().upsertAll(bom.mapIndexed { i, line -> line.copy(id = 0, productId = id, sortOrder = i) })
        }
        id
    }

    /**
     * [productId] 단품을 [from] 날짜부터 생산하면 자재로 들어가게 한다. [materialId]가 없으면 [draft]로 자재를 새로 만든다.
     * [moveOpening]이면 그달 사내 시작재고도 자재 시작재고로 옮긴다.
     */
    suspend fun linkMadeMaterial(
        productId: Long,
        materialId: Long?,
        draft: MaterialEntity?,
        from: String,
        moveOpening: Boolean
    ): String? = db.withTransaction {
        val product = db.products().get(productId) ?: return@withTransaction "단품을 찾을 수 없습니다"
        val reason = MadeMaterial.blockReason(
            inFinished = db.composition().countForProduct(productId) + db.support().countForProduct(productId) > 0,
            inOwnBom = db.bom().forProduct(productId).any { it.materialId == materialId }
        )
        if (reason != null) return@withTransaction reason
        val target = materialId ?: run {
            val used = db.materials().getAll().map { it.codeNo }.toHashSet()
            val code = nextMaterialNo().takeIf { it !in used } ?: (1..CodeNo.MAX).firstOrNull { it !in used }
                ?: return@withTransaction "자재번호 ${CodeNo.MAX}개를 다 썼습니다"
            db.materials().insert((draft ?: return@withTransaction "자재를 고르세요").copy(id = 0, codeNo = code))
        }
        db.products().update(
            product.copy(madeMaterialId = target, madeFrom = from, updatedAt = System.currentTimeMillis())
        )
        if (moveOpening) {
            val month = YearMonthKey.parse(from.take(7))
            val qty = db.productOpenings().forMonth(month.value).firstOrNull { it.productId == productId }?.qty ?: 0
            if (qty > 0) {
                val before = db.openings().forMonth(month.value).firstOrNull { it.materialId == target }?.qty ?: 0.0
                setOpening(target, month, before + qty)
                setProductOpening(productId, month, 0)
            }
        }
        null
    }

    suspend fun unlinkMadeMaterial(productId: Long) = db.withTransaction {
        val product = db.products().get(productId) ?: return@withTransaction
        db.products().update(product.copy(madeMaterialId = 0, madeFrom = "", updatedAt = System.currentTimeMillis()))
    }

    suspend fun planBomImport(rows: List<List<String>>): BomImport.Plan = withContext(Dispatchers.IO) {
        val materials = db.materials().getAll()
        val materialCode = materials.associate { it.id to it.codeNo }
        val bomByProduct = db.bom().getAll().groupBy { it.productId }
        val products = db.products().getAll().map { p ->
            BomImport.ProductRef(
                id = p.id,
                codeNo = p.codeNo,
                bom = bomByProduct[p.id].orEmpty().sortedBy { it.sortOrder }.map {
                    BomImport.Line(it.materialId, materialCode[it.materialId] ?: -1, it.usQty)
                }
            )
        }
        BomImport.plan(rows, products, materials.associate { it.codeNo to it.id })
    }

    suspend fun applyBomImport(changes: List<BomImport.Change>) = db.withTransaction {
        changes.forEach { change ->
            db.bom().deleteForProduct(change.productId)
            if (change.lines.isNotEmpty()) {
                db.bom().upsertAll(
                    change.lines.mapIndexed { i, line ->
                        ProductBomEntity(productId = change.productId, materialId = line.materialId, usQty = line.usQty, sortOrder = i)
                    }
                )
            }
        }
    }

    /** [opened]는 수정 화면을 열었을 때의 값. [lines]와 [support]가 null이면 손대지 않은 것이라 그대로 둔다. */
    suspend fun saveFinished(
        item: FinishedGoodEntity,
        lines: List<Triple<Long, Int, Long>>?,
        support: List<Pair<Long, Int>>? = null,
        opened: FinishedGoodEntity? = null
    ): Long = db.withTransaction {
        val id = if (item.id == 0L) db.finished().insert(item) else {
            val now = db.finished().getAll().firstOrNull { it.id == item.id }
            val merged = if (opened != null && now != null) EditMerge.finished(opened, item, now) else item
            db.finished().update(merged.copy(updatedAt = System.currentTimeMillis()))
            item.id
        }
        if (lines != null) db.composition().deleteForFinished(id)
        if (!lines.isNullOrEmpty()) {
            db.composition().upsertAll(
                lines.mapIndexed { i, (pid, qty, placeId) ->
                    FinishedCompositionEntity(
                        finishedGoodId = id,
                        productId = pid,
                        sortOrder = i,
                        qty = qty.coerceAtLeast(1),
                        placeId = placeId
                    )
                }
            )
        }
        if (support != null) db.support().deleteForFinished(id)
        if (!support.isNullOrEmpty()) {
            db.support().upsertAll(
                support.mapIndexed { i, (pid, qty) ->
                    FinishedSupportEntity(finishedGoodId = id, productId = pid, sortOrder = i, qty = qty.coerceAtLeast(1))
                }
            )
        }
        id
    }

    suspend fun setFinishedProduction(finishedId: Long, workDate: String, qty: Int) {
        if (qty <= 0) db.finishedProduction().delete(finishedId, workDate)
        else db.finishedProduction().upsert(FinishedProductionEntity(finishedGoodId = finishedId, workDate = workDate, qty = qty))
    }

    suspend fun setProductOpening(productId: Long, month: YearMonthKey, qty: Int, sequenceQty: Int? = null) {
        val existing = db.productOpenings().forMonth(month.value).firstOrNull { it.productId == productId }
        db.productOpenings().upsert(
            ProductOpeningEntity(
                productId = productId,
                yearMonth = month.value,
                qty = qty,
                sequenceQty = sequenceQty ?: existing?.sequenceQty ?: 0
            )
        )
    }

    suspend fun setSequenceShipment(productId: Long, workDate: String, qty: Int) {
        if (qty <= 0) db.sequenceShipments().delete(productId, workDate)
        else db.sequenceShipments().upsert(SequenceShipmentEntity(productId = productId, workDate = workDate, qty = qty))
    }

    suspend fun setSequenceScrap(productId: Long, workDate: String, qty: Int, note: String) {
        if (qty <= 0) db.sequenceScraps().delete(productId, workDate)
        else db.sequenceScraps().upsert(
            SequenceScrapEntity(productId = productId, workDate = workDate, qty = qty, note = note.trim())
        )
    }

    suspend fun saveSequencePlace(name: String, id: Long = 0): String? = db.withTransaction {
        val clean = name.trim()
        if (clean.isEmpty()) return@withTransaction "장소 이름을 넣으세요"
        if (db.sequencePlaces().countName(clean, id) > 0) return@withTransaction "같은 이름의 서열장이 있습니다"
        val existing = db.sequencePlaces().getAll().firstOrNull { it.id == id }
        val order = existing?.sortOrder ?: (db.sequencePlaces().getAll().size)
        db.sequencePlaces().upsert(
            SequencePlaceEntity(
                id = id,
                name = clean,
                sortOrder = order,
                isActive = existing?.isActive ?: true
            )
        )
        null
    }

    suspend fun deleteSequencePlace(id: Long): String? = db.withTransaction {
        if (db.sequenceDays().countForPlace(id) > 0) return@withTransaction "이 서열장 입고·지원·불량을 먼저 지우세요"
        if (db.sequencePlaceOpenings().countForPlace(id) > 0) return@withTransaction "이 서열장 시작재고를 먼저 0으로 고치세요"
        db.sequencePlaceOpenings().deleteForPlace(id)
        db.sequencePlaceLimits().deleteForPlace(id)
        db.sequencePlaces().delete(id)
        null
    }

    suspend fun setSequenceDay(
        placeId: Long,
        productId: Long,
        workDate: String,
        inbound: Int,
        support: Int,
        defect: Int,
        note: String,
        release: Int = 0
    ) {
        if (inbound <= 0 && support <= 0 && defect <= 0 && release <= 0) {
            db.sequenceDays().delete(placeId, productId, workDate)
        } else {
            db.sequenceDays().upsert(
                SequenceDayEntity(
                    placeId = placeId,
                    productId = productId,
                    workDate = workDate,
                    inbound = inbound.coerceAtLeast(0),
                    supportQty = support.coerceAtLeast(0),
                    defect = defect.coerceAtLeast(0),
                    note = note.trim(),
                    releaseQty = release.coerceAtLeast(0)
                )
            )
        }
    }

    suspend fun setPlaceOpening(placeId: Long, productId: Long, month: YearMonthKey, qty: Int) = db.withTransaction {
        val existing = db.sequencePlaceOpenings().forMonth(month.value)
            .firstOrNull { it.placeId == placeId && it.productId == productId }
        if (qty == 0) {
            if (existing != null) db.sequencePlaceOpenings().delete(existing.id)
            return@withTransaction
        }
        db.sequencePlaceOpenings().upsert(
            SequencePlaceOpeningEntity(
                id = existing?.id ?: 0,
                placeId = placeId,
                productId = productId,
                yearMonth = month.value,
                qty = qty
            )
        )
    }

    /** [qty]가 null이면 정한 리미트를 지우고 단품 안전재고를 따른다. */
    suspend fun setPlaceLimit(placeId: Long, productId: Long, qty: Int?) = db.withTransaction {
        db.sequencePlaceLimits().delete(placeId, productId)
        if (qty != null) {
            db.sequencePlaceLimits().upsertAll(
                listOf(SequencePlaceLimitEntity(placeId = placeId, productId = productId, qty = qty.coerceAtLeast(0)))
            )
        }
    }

    suspend fun addMovement(item: StockMovementEntity) {
        db.movements().insert(item)
    }

    /**
     * 서버와 맞추면 행의 id가 바뀐다. 화면에 있던 id로 바로 지우면 다른 이력이 지워질 수 있어
     * 내용이 같은 행을 찾아 지운다. 이미 없으면 false.
     */
    suspend fun deleteMovement(item: StockMovementEntity, materialId: Long = item.materialId): Boolean =
        db.withTransaction {
            fun same(row: StockMovementEntity) = row.materialId == materialId && row.type == item.type &&
                row.qty == item.qty && row.occurredOn == item.occurredOn && row.note == item.note
            val rows = db.movements().forMonth(item.occurredOn.take(7)).filter(::same)
            val hit = rows.firstOrNull { it.id == item.id } ?: rows.firstOrNull()
            if (hit != null) db.movements().delete(hit)
            hit != null
        }

    suspend fun movementsNoted(workDate: String, note: String): List<StockMovementEntity> =
        db.movements().forMonth(workDate.take(7)).filter { it.occurredOn == workDate && it.note == note }

    // 서버와 맞추면 id가 바뀌므로, 화면이 갖고 있던 id 대신 번호로 지금 행을 찾는다. 없으면 null.
    suspend fun materialIdOf(id: Long, codeNo: Int?): Long? =
        db.materials().getAll().firstOrNull { if (codeNo != null) it.codeNo == codeNo else it.id == id }?.id

    suspend fun productIdOf(id: Long, codeNo: Int?): Long? =
        db.products().getAll().firstOrNull { if (codeNo != null) it.codeNo == codeNo else it.id == id }?.id

    suspend fun finishedIdOf(id: Long, codeNo: Int?): Long? =
        db.finished().getAll().firstOrNull { if (codeNo != null) it.codeNo == codeNo else it.id == id }?.id

    suspend fun placeIdOf(id: Long, name: String?): Long? =
        db.sequencePlaces().getAll().firstOrNull { if (name != null) it.name == name else it.id == id }?.id

    suspend fun setProduction(productId: Long, workDate: String, qty: Int) {
        if (qty <= 0) db.production().delete(productId, workDate)
        else db.production().upsert(DailyProductionEntity(productId = productId, workDate = workDate, qty = qty))
    }

    suspend fun setProductPlan(productId: Long, month: YearMonthKey, qty: Int) {
        db.productPlans().upsert(ProductPlanEntity(productId = productId, yearMonth = month.value, qty = qty))
    }

    suspend fun setFinishedPlan(finishedId: Long, month: YearMonthKey, qty: Int) {
        db.monthlyPlans().upsert(MonthlyPlanEntity(finishedGoodId = finishedId, yearMonth = month.value, qty = qty))
    }

    suspend fun setOpening(materialId: Long, month: YearMonthKey, qty: Double) {
        db.openings().upsert(OpeningStockEntity(materialId = materialId, yearMonth = month.value, qty = qty))
    }

    suspend fun applyStocktake(
        month: YearMonthKey,
        counts: Map<Long, Double>,
        notes: Map<Long, String>,
        staffName: String,
        date: String
    ) = db.withTransaction {
        val workspace = buildWorkspace(month)
        counts.forEach { (materialId, physical) ->
            val snap = workspace.materials.firstOrNull { it.id == materialId } ?: return@forEach
            val diff = physical - snap.current
            if (kotlin.math.abs(diff) < 0.0001) return@forEach
            val reason = notes[materialId]?.trim().orEmpty()
            db.movements().insert(
                StockMovementEntity(
                    materialId = materialId,
                    type = MovementType.ADJUST.name,
                    qty = diff,
                    unitPrice = snap.unitPrice,
                    occurredOn = date,
                    note = if (reason.isBlank()) "재고조사 조정" else "재고조사 조정 · $reason",
                    createdBy = staffName
                )
            )
        }
    }

    suspend fun closeMonth(month: YearMonthKey, staffName: String) = db.withTransaction {
        val workspace = buildWorkspace(month)
        val next = month.next()
        workspace.materials.forEach { m ->
            db.openings().upsert(
                OpeningStockEntity(materialId = m.id, yearMonth = next.value, qty = m.current)
            )
        }
        workspace.products.forEach { p ->
            db.productOpenings().upsert(
                ProductOpeningEntity(
                    productId = p.id,
                    yearMonth = next.value,
                    qty = p.inhouse,
                    sequenceQty = p.sequence
                )
            )
            p.places.forEach { place ->
                db.sequencePlaceOpenings().upsert(
                    SequencePlaceOpeningEntity(
                        placeId = place.placeId,
                        productId = p.id,
                        yearMonth = next.value,
                        qty = place.current
                    )
                )
            }
        }
        db.closes().upsert(
            MonthCloseEntity(yearMonth = month.value, closedAt = System.currentTimeMillis(), closedBy = staffName)
        )
    }

    suspend fun reopenMonth(month: YearMonthKey) {
        db.closes().delete(month.value)
    }

    suspend fun seedSample() = withContext(Dispatchers.IO) {
        SeedData.populate(db)
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        db.clearAllTables()
    }

    suspend fun exportBundle(): BackupBundle = withContext(Dispatchers.IO) {
        BackupBundle(
        materials = db.materials().getAll(),
        openings = db.openings().getAll(),
        movements = db.movements().getAll(),
        products = db.products().getAll(),
        bom = db.bom().getAll(),
        production = db.production().getAll(),
        productPlans = db.productPlans().getAll(),
        finished = db.finished().getAll(),
        composition = db.composition().getAll(),
        monthlyPlans = db.monthlyPlans().getAll(),
        closes = db.closes().getAll(),
        productOpenings = db.productOpenings().getAll(),
        finishedProduction = db.finishedProduction().getAll(),
        sequenceShipments = db.sequenceShipments().getAll(),
        sequenceScraps = db.sequenceScraps().getAll(),
        finishedSupport = db.support().getAll(),
        sequencePlaces = db.sequencePlaces().getAll(),
        sequenceDays = db.sequenceDays().getAll(),
        sequencePlaceOpenings = db.sequencePlaceOpenings().getAll(),
        sequencePlaceLimits = db.sequencePlaceLimits().getAll()
        )
    }

    /** 한 번에 바꿔서, 도중에 목록이 비었다가 다시 차며 스크롤이 맨 위로 가는 일이 없게 한다. */
    /** 서버가 정한 번호로 바꾼다. 번호는 겹칠 수 없어 음수로 옮겼다가 되돌린다. */
    suspend fun renumber(target: String, numbers: Map<Int, Int>) = db.withTransaction {
        for (sign in listOf(-1, 1)) {
            fun next(codeNo: Int): Int? = if (sign < 0) numbers[codeNo]?.unaryMinus() else (-codeNo).takeIf { codeNo < 0 }
            when (target) {
                MasterEdits.MATERIAL -> db.materials().getAll().forEach { row -> next(row.codeNo)?.let { db.materials().update(row.copy(codeNo = it)) } }
                MasterEdits.PRODUCT -> db.products().getAll().forEach { row -> next(row.codeNo)?.let { db.products().update(row.copy(codeNo = it)) } }
                MasterEdits.FINISHED -> db.finished().getAll().forEach { row -> next(row.codeNo)?.let { db.finished().update(row.copy(codeNo = it)) } }
            }
        }
    }

    suspend fun restoreBundle(bundle: BackupBundle) = withContext(Dispatchers.IO) {
        db.withTransaction {
            val sql = db.openHelper.writableDatabase
            ALL_TABLES.forEach { sql.execSQL("DELETE FROM $it") }
            restoreWithIds(bundle)
        }
    }

    private companion object {
        val ALL_TABLES = listOf(
            "materials", "opening_stocks", "stock_movements", "products", "product_openings",
            "product_bom", "daily_production", "product_plans", "finished_goods",
            "finished_composition", "finished_support", "finished_production", "monthly_plans",
            "month_closes", "sequence_shipments", "sequence_scraps",
            "sequence_days", "sequence_place_openings", "sequence_place_limits", "sequence_places"
        )
    }

    private suspend fun restoreWithIds(bundle: BackupBundle) {
        if (bundle.materials.isNotEmpty()) db.materials().insertAll(bundle.materials)
        if (bundle.openings.isNotEmpty()) db.openings().upsertAll(bundle.openings)
        if (bundle.movements.isNotEmpty()) db.movements().insertAll(bundle.movements)
        if (bundle.products.isNotEmpty()) db.products().insertAll(bundle.products)
        if (bundle.bom.isNotEmpty()) db.bom().upsertAll(bundle.bom)
        if (bundle.production.isNotEmpty()) db.production().upsertAll(bundle.production)
        bundle.productPlans.forEach { db.productPlans().upsert(it) }
        if (bundle.finished.isNotEmpty()) db.finished().insertAll(bundle.finished)
        if (bundle.composition.isNotEmpty()) db.composition().upsertAll(bundle.composition)
        bundle.monthlyPlans.forEach { db.monthlyPlans().upsert(it) }
        bundle.closes.forEach { db.closes().upsert(it) }
        if (bundle.productOpenings.isNotEmpty()) db.productOpenings().upsertAll(bundle.productOpenings)
        if (bundle.finishedProduction.isNotEmpty()) db.finishedProduction().upsertAll(bundle.finishedProduction)
        if (bundle.finishedSupport.isNotEmpty()) db.support().upsertAll(bundle.finishedSupport)
        if (bundle.sequenceShipments.isNotEmpty()) db.sequenceShipments().upsertAll(bundle.sequenceShipments)
        if (bundle.sequenceScraps.isNotEmpty()) db.sequenceScraps().upsertAll(bundle.sequenceScraps)
        if (bundle.sequencePlaces.isNotEmpty()) db.sequencePlaces().upsertAll(bundle.sequencePlaces)
        if (bundle.sequenceDays.isNotEmpty()) db.sequenceDays().upsertAll(bundle.sequenceDays)
        if (bundle.sequencePlaceOpenings.isNotEmpty()) db.sequencePlaceOpenings().upsertAll(bundle.sequencePlaceOpenings)
        if (bundle.sequencePlaceLimits.isNotEmpty()) db.sequencePlaceLimits().upsertAll(bundle.sequencePlaceLimits)
        foldLegacySequence()
    }

    private suspend fun foldLegacySequence() {
        if (db.sequencePlaces().getAll().isNotEmpty()) return
        val shipments = db.sequenceShipments().getAll()
        val scraps = db.sequenceScraps().getAll()
        val openings = db.productOpenings().getAll().filter { it.sequenceQty != 0 }
        if (shipments.isEmpty() && scraps.isEmpty() && openings.isEmpty()) return
        val placeId = db.sequencePlaces().upsert(SequencePlaceEntity(name = "서열", sortOrder = 0, isActive = true))
        val scrapByKey = scraps.associateBy { it.productId to it.workDate }
        val seen = mutableSetOf<Pair<Long, String>>()
        shipments.forEach { row ->
            val key = row.productId to row.workDate
            seen += key
            val scrap = scrapByKey[key]
            db.sequenceDays().upsert(
                SequenceDayEntity(
                    placeId = placeId,
                    productId = row.productId,
                    workDate = row.workDate,
                    inbound = row.qty,
                    defect = scrap?.qty ?: 0,
                    note = scrap?.note.orEmpty()
                )
            )
        }
        scraps.forEach { row ->
            if (row.productId to row.workDate in seen) return@forEach
            db.sequenceDays().upsert(
                SequenceDayEntity(
                    placeId = placeId,
                    productId = row.productId,
                    workDate = row.workDate,
                    defect = row.qty,
                    note = row.note
                )
            )
        }
        openings.forEach { row ->
            db.sequencePlaceOpenings().upsert(
                SequencePlaceOpeningEntity(
                    placeId = placeId,
                    productId = row.productId,
                    yearMonth = row.yearMonth,
                    qty = row.sequenceQty
                )
            )
        }
    }
}

data class Workspace(
    val month: YearMonthKey,
    val closed: Boolean,
    val materials: List<MaterialSnapshot>,
    val products: List<ProductSnapshot>,
    val finished: List<FinishedSnapshot>,
    val production: List<DailyProductionEntity>,
    val movements: List<StockMovementEntity>,
    val report: MonthReport,
    val required: List<RequiredMaterial>,
    val finishedOutput: List<FinishedProductionEntity> = emptyList(),
    val sequenceShipments: List<SequenceShipmentEntity> = emptyList(),
    val sequenceScraps: List<SequenceScrapEntity> = emptyList(),
    val sequencePlaces: List<SequencePlaceEntity> = emptyList(),
    val sequenceDays: List<SequenceDayEntity> = emptyList(),
    /** 자체생산 입고를 이력에 보여 주기 위한 줄. 저장된 기록이 아니라 생산실적에서 만들고, id가 음수다. */
    val madeRows: List<StockMovementEntity> = emptyList()
)

data class BackupBundle(
    val materials: List<MaterialEntity> = emptyList(),
    val openings: List<OpeningStockEntity> = emptyList(),
    val movements: List<StockMovementEntity> = emptyList(),
    val products: List<ProductEntity> = emptyList(),
    val bom: List<ProductBomEntity> = emptyList(),
    val production: List<DailyProductionEntity> = emptyList(),
    val productPlans: List<ProductPlanEntity> = emptyList(),
    val finished: List<FinishedGoodEntity> = emptyList(),
    val composition: List<FinishedCompositionEntity> = emptyList(),
    val monthlyPlans: List<MonthlyPlanEntity> = emptyList(),
    val closes: List<MonthCloseEntity> = emptyList(),
    val productOpenings: List<ProductOpeningEntity> = emptyList(),
    val finishedProduction: List<FinishedProductionEntity> = emptyList(),
    val sequenceShipments: List<SequenceShipmentEntity> = emptyList(),
    val sequenceScraps: List<SequenceScrapEntity> = emptyList(),
    val finishedSupport: List<FinishedSupportEntity> = emptyList(),
    val sequencePlaces: List<SequencePlaceEntity> = emptyList(),
    val sequenceDays: List<SequenceDayEntity> = emptyList(),
    val sequencePlaceOpenings: List<SequencePlaceOpeningEntity> = emptyList(),
    val sequencePlaceLimits: List<SequencePlaceLimitEntity> = emptyList()
)
