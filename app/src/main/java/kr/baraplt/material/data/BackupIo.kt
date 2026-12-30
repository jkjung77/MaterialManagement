package kr.baraplt.material.data

import kr.baraplt.material.data.entity.DailyProductionEntity
import kr.baraplt.material.data.entity.FinishedCompositionEntity
import kr.baraplt.material.data.entity.FinishedGoodEntity
import kr.baraplt.material.data.entity.FinishedProductionEntity
import kr.baraplt.material.data.entity.ProductOpeningEntity
import kr.baraplt.material.data.entity.SequenceDayEntity
import kr.baraplt.material.data.entity.SequencePlaceEntity
import kr.baraplt.material.data.entity.SequencePlaceLimitEntity
import kr.baraplt.material.data.entity.SequencePlaceOpeningEntity
import kr.baraplt.material.data.entity.SequenceShipmentEntity
import kr.baraplt.material.data.entity.SequenceScrapEntity
import kr.baraplt.material.data.entity.FinishedSupportEntity
import kr.baraplt.material.data.entity.MaterialEntity
import kr.baraplt.material.data.entity.MonthCloseEntity
import kr.baraplt.material.data.entity.MonthlyPlanEntity
import kr.baraplt.material.data.entity.OpeningStockEntity
import kr.baraplt.material.data.entity.ProductBomEntity
import kr.baraplt.material.data.entity.ProductEntity
import kr.baraplt.material.data.entity.ProductPlanEntity
import kr.baraplt.material.data.entity.StockMovementEntity
import kr.baraplt.material.data.repo.BackupBundle
import org.json.JSONArray
import org.json.JSONObject

object BackupIo {
    fun toJson(bundle: BackupBundle): String {
        val root = JSONObject()
        root.put("version", 1)
        root.put("materials", JSONArray().also { arr ->
            bundle.materials.forEach { m ->
                arr.put(
                    JSONObject()
                        .put("id", m.id).put("codeNo", m.codeNo).put("name", m.name)
                        .put("unit", m.unit).put("packUnit", m.packUnit)
                        .put("unitPrice", m.unitPrice).put("safetyStock", m.safetyStock)
                        .put("leadTimeDays", m.leadTimeDays).put("note", m.note)
                        .put("isActive", m.isActive).put("updatedAt", m.updatedAt).put("barcode", m.barcode)
                )
            }
        })
        root.put("openings", JSONArray().also { arr ->
            bundle.openings.forEach {
                arr.put(JSONObject().put("id", it.id).put("materialId", it.materialId).put("yearMonth", it.yearMonth).put("qty", it.qty))
            }
        })
        root.put("movements", JSONArray().also { arr ->
            bundle.movements.forEach {
                arr.put(
                    JSONObject().put("id", it.id).put("materialId", it.materialId).put("type", it.type)
                        .put("qty", it.qty).put("unitPrice", it.unitPrice).put("occurredOn", it.occurredOn)
                        .put("note", it.note).put("createdAt", it.createdAt).put("createdBy", it.createdBy)
                )
            }
        })
        root.put("products", JSONArray().also { arr ->
            bundle.products.forEach {
                arr.put(JSONObject().put("id", it.id).put("codeNo", it.codeNo).put("name", it.name).put("sellPrice", it.sellPrice).put("isActive", it.isActive).put("updatedAt", it.updatedAt).put("barcode", it.barcode).put("safetyStock", it.safetyStock).put("madeMaterialId", it.madeMaterialId).put("madeFrom", it.madeFrom))
            }
        })
        root.put("bom", JSONArray().also { arr ->
            bundle.bom.forEach {
                arr.put(JSONObject().put("id", it.id).put("productId", it.productId).put("materialId", it.materialId).put("usQty", it.usQty).put("sortOrder", it.sortOrder))
            }
        })
        root.put("production", JSONArray().also { arr ->
            bundle.production.forEach {
                arr.put(JSONObject().put("id", it.id).put("productId", it.productId).put("workDate", it.workDate).put("qty", it.qty))
            }
        })
        root.put("productPlans", JSONArray().also { arr ->
            bundle.productPlans.forEach {
                arr.put(JSONObject().put("id", it.id).put("productId", it.productId).put("yearMonth", it.yearMonth).put("qty", it.qty))
            }
        })
        root.put("finished", JSONArray().also { arr ->
            bundle.finished.forEach {
                arr.put(JSONObject().put("id", it.id).put("codeNo", it.codeNo).put("name", it.name).put("sellPrice", it.sellPrice).put("isActive", it.isActive).put("updatedAt", it.updatedAt).put("barcode", it.barcode))
            }
        })
        root.put("composition", JSONArray().also { arr ->
            bundle.composition.forEach {
                val placeName = bundle.sequencePlaces.firstOrNull { place -> place.id == it.placeId }?.name.orEmpty()
                arr.put(
                    JSONObject().put("id", it.id).put("finishedGoodId", it.finishedGoodId)
                        .put("productId", it.productId).put("sortOrder", it.sortOrder).put("qty", it.qty)
                        .put("placeId", it.placeId).put("placeName", placeName)
                )
            }
        })
        root.put("monthlyPlans", JSONArray().also { arr ->
            bundle.monthlyPlans.forEach {
                arr.put(JSONObject().put("id", it.id).put("finishedGoodId", it.finishedGoodId).put("yearMonth", it.yearMonth).put("qty", it.qty))
            }
        })
        root.put("closes", JSONArray().also { arr ->
            bundle.closes.forEach {
                arr.put(JSONObject().put("yearMonth", it.yearMonth).put("closedAt", it.closedAt).put("closedBy", it.closedBy))
            }
        })
        root.put("productOpenings", JSONArray().also { arr ->
            bundle.productOpenings.forEach {
                arr.put(
                    JSONObject().put("id", it.id).put("productId", it.productId)
                        .put("yearMonth", it.yearMonth).put("qty", it.qty).put("sequenceQty", it.sequenceQty)
                )
            }
        })
        root.put("finishedProduction", JSONArray().also { arr ->
            bundle.finishedProduction.forEach {
                arr.put(JSONObject().put("id", it.id).put("finishedGoodId", it.finishedGoodId).put("workDate", it.workDate).put("qty", it.qty))
            }
        })
        root.put("sequenceShipments", JSONArray().also { arr ->
            bundle.sequenceShipments.forEach {
                arr.put(JSONObject().put("id", it.id).put("productId", it.productId).put("workDate", it.workDate).put("qty", it.qty))
            }
        })
        root.put("sequenceScraps", JSONArray().also { arr ->
            bundle.sequenceScraps.forEach {
                arr.put(
                    JSONObject().put("id", it.id).put("productId", it.productId)
                        .put("workDate", it.workDate).put("qty", it.qty).put("note", it.note)
                )
            }
        })
        root.put("sequencePlaces", JSONArray().also { arr ->
            bundle.sequencePlaces.forEach {
                arr.put(JSONObject().put("id", it.id).put("name", it.name).put("sortOrder", it.sortOrder).put("isActive", it.isActive))
            }
        })
        root.put("sequenceDays", JSONArray().also { arr ->
            bundle.sequenceDays.forEach {
                arr.put(
                    JSONObject().put("id", it.id).put("placeId", it.placeId).put("productId", it.productId)
                        .put("workDate", it.workDate).put("inbound", it.inbound).put("support", it.supportQty)
                        .put("defect", it.defect).put("note", it.note).put("release", it.releaseQty)
                )
            }
        })
        root.put("sequencePlaceOpenings", JSONArray().also { arr ->
            bundle.sequencePlaceOpenings.forEach {
                arr.put(
                    JSONObject().put("id", it.id).put("placeId", it.placeId).put("productId", it.productId)
                        .put("yearMonth", it.yearMonth).put("qty", it.qty)
                )
            }
        })
        root.put("sequencePlaceLimits", JSONArray().also { arr ->
            bundle.sequencePlaceLimits.forEach {
                arr.put(JSONObject().put("id", it.id).put("placeId", it.placeId).put("productId", it.productId).put("qty", it.qty))
            }
        })
        root.put("finishedSupport", JSONArray().also { arr ->
            bundle.finishedSupport.forEach {
                arr.put(
                    JSONObject().put("id", it.id).put("finishedGoodId", it.finishedGoodId)
                        .put("productId", it.productId).put("sortOrder", it.sortOrder).put("qty", it.qty)
                )
            }
        })
        return root.toString(2)
    }

    /** 사용자가 고른 파일. 다른 파일을 고르면 빈 자료로 덮이므로 백업이 맞는지 먼저 본다. */
    fun fromBackup(text: String): BackupBundle {
        require((JSONObject(text).optJSONArray("materials")?.length() ?: 0) > 0) { "백업 파일이 아닙니다" }
        return fromJson(text)
    }

    fun fromJson(text: String): BackupBundle {
        val root = JSONObject(text)
        return BackupBundle(
            materials = root.optJSONArray("materials").orEmpty().map { o ->
                MaterialEntity(
                    id = o.optLong("id"), codeNo = o.optInt("codeNo"), name = o.optString("name"),
                    unit = o.optString("unit"), packUnit = o.optString("packUnit"),
                    unitPrice = o.optDouble("unitPrice", 0.0), safetyStock = o.optDouble("safetyStock", 0.0),
                    leadTimeDays = o.optInt("leadTimeDays"), note = o.optString("note"),
                    isActive = o.optBoolean("isActive", true), updatedAt = o.optLong("updatedAt"),
                    barcode = o.optString("barcode")
                )
            },
            openings = root.optJSONArray("openings").orEmpty().map {
                OpeningStockEntity(it.optLong("id"), it.optLong("materialId"), it.optString("yearMonth"), it.optDouble("qty", 0.0))
            },
            movements = root.optJSONArray("movements").orEmpty().map {
                StockMovementEntity(
                    it.optLong("id"), it.optLong("materialId"), it.optString("type"),
                    it.optDouble("qty", 0.0), it.optDouble("unitPrice", 0.0), it.optString("occurredOn"),
                    it.optString("note"), it.optLong("createdAt"), it.optString("createdBy")
                )
            },
            products = root.optJSONArray("products").orEmpty().map {
                ProductEntity(it.optLong("id"), it.optInt("codeNo"), it.optString("name"), it.optDouble("sellPrice", 0.0), it.optBoolean("isActive", true), it.optLong("updatedAt"), it.optString("barcode"), it.optInt("safetyStock"), it.optLong("madeMaterialId"), it.optString("madeFrom"))
            },
            bom = root.optJSONArray("bom").orEmpty().map {
                ProductBomEntity(it.optLong("id"), it.optLong("productId"), it.optLong("materialId"), it.optDouble("usQty", 0.0), it.optInt("sortOrder"))
            },
            production = root.optJSONArray("production").orEmpty().map {
                DailyProductionEntity(it.optLong("id"), it.optLong("productId"), it.optString("workDate"), it.optInt("qty"))
            },
            productPlans = root.optJSONArray("productPlans").orEmpty().map {
                ProductPlanEntity(it.optLong("id"), it.optLong("productId"), it.optString("yearMonth"), it.optInt("qty"))
            },
            finished = root.optJSONArray("finished").orEmpty().map {
                FinishedGoodEntity(it.optLong("id"), it.optInt("codeNo"), it.optString("name"), it.optDouble("sellPrice", 0.0), it.optBoolean("isActive", true), it.optLong("updatedAt"), it.optString("barcode"))
            },
            composition = root.optJSONArray("composition").orEmpty().map {
                FinishedCompositionEntity(
                    it.optLong("id"), it.optLong("finishedGoodId"), it.optLong("productId"),
                    it.optInt("sortOrder"), it.optInt("qty", 1).coerceAtLeast(1), it.optLong("placeId")
                )
            },
            monthlyPlans = root.optJSONArray("monthlyPlans").orEmpty().map {
                MonthlyPlanEntity(it.optLong("id"), it.optLong("finishedGoodId"), it.optString("yearMonth"), it.optInt("qty"))
            },
            closes = root.optJSONArray("closes").orEmpty().map {
                MonthCloseEntity(it.optString("yearMonth"), it.optLong("closedAt"), it.optString("closedBy"))
            },
            productOpenings = root.optJSONArray("productOpenings").orEmpty().map {
                ProductOpeningEntity(
                    it.optLong("id"), it.optLong("productId"), it.optString("yearMonth"),
                    it.optInt("qty"), it.optInt("sequenceQty")
                )
            },
            finishedProduction = root.optJSONArray("finishedProduction").orEmpty().map {
                FinishedProductionEntity(it.optLong("id"), it.optLong("finishedGoodId"), it.optString("workDate"), it.optInt("qty"))
            },
            sequenceShipments = root.optJSONArray("sequenceShipments").orEmpty().map {
                SequenceShipmentEntity(it.optLong("id"), it.optLong("productId"), it.optString("workDate"), it.optInt("qty"))
            },
            sequenceScraps = root.optJSONArray("sequenceScraps").orEmpty().map {
                SequenceScrapEntity(
                    it.optLong("id"), it.optLong("productId"), it.optString("workDate"),
                    it.optInt("qty"), it.optString("note")
                )
            },
            sequencePlaces = root.optJSONArray("sequencePlaces").orEmpty().map {
                SequencePlaceEntity(it.optLong("id"), it.optString("name"), it.optInt("sortOrder"), it.optBoolean("isActive", true))
            },
            sequenceDays = root.optJSONArray("sequenceDays").orEmpty().map {
                SequenceDayEntity(
                    it.optLong("id"), it.optLong("placeId"), it.optLong("productId"), it.optString("workDate"),
                    it.optInt("inbound"), it.optInt("support"), it.optInt("defect"), it.optString("note"),
                    it.optInt("release")
                )
            },
            sequencePlaceOpenings = root.optJSONArray("sequencePlaceOpenings").orEmpty().map {
                SequencePlaceOpeningEntity(
                    it.optLong("id"), it.optLong("placeId"), it.optLong("productId"),
                    it.optString("yearMonth"), it.optInt("qty")
                )
            },
            sequencePlaceLimits = root.optJSONArray("sequencePlaceLimits").orEmpty().map {
                SequencePlaceLimitEntity(it.optLong("id"), it.optLong("placeId"), it.optLong("productId"), it.optInt("qty"))
            },
            finishedSupport = root.optJSONArray("finishedSupport").orEmpty().map {
                FinishedSupportEntity(
                    it.optLong("id"), it.optLong("finishedGoodId"), it.optLong("productId"),
                    it.optInt("sortOrder"), it.optInt("qty", 1).coerceAtLeast(1)
                )
            }
        )
    }
}

private fun JSONArray?.orEmpty(): List<JSONObject> {
    if (this == null) return emptyList()
    return buildList {
        for (i in 0 until length()) add(getJSONObject(i))
    }
}
