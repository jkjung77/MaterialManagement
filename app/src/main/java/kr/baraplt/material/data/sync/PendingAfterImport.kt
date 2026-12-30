package kr.baraplt.material.data.sync

import org.json.JSONArray
import org.json.JSONObject

object PendingAfterImport {
    data class MovementKey(
        val codeNo: Int,
        val materialId: Long,
        val type: String,
        val qty: Double,
        val occurredOn: String,
        val unitPrice: Double
    )

    /** 거절 이유에 어느 항목인지 덧붙인다. */
    fun describe(rejected: JSONObject, pending: List<JSONObject>): String {
        val reason = rejected.optString("message").ifBlank { "서버가 받지 않았습니다" }
        val uid = rejected.optString("clientUid")
        val item = pending.firstOrNull { uid.isNotBlank() && it.optString("clientUid") == uid } ?: return "$reason."
        val day = item.optString("occurredOn").ifBlank { item.optString("workDate") }
        val where = day.ifBlank { item.optString("yearMonth") }.ifBlank { item.optString("placeName") }
        return "$reason(NO.${item.optInt("codeNo")} · $where)."
    }

    /** 아직 서버에 안 보낸 입출고를 지울 때, 서버 삭제 대신 취소할 대기 항목 위치. 없으면 -1. */
    fun unsentMovementIndex(pendingMovements: List<MovementKey>, target: MovementKey): Int =
        pendingMovements.indexOfFirst { sameMovement(it, target) }

    fun cancelUnsentMovement(pending: JSONArray, target: MovementKey): JSONArray? {
        val positions = (0 until pending.length()).filter { pending.optJSONObject(it)?.optString("kind") == "movement" }
        val hit = unsentMovementIndex(positions.map { pending.getJSONObject(it).toMovementKey() }, target)
        if (hit < 0) return null
        val next = JSONArray()
        for (i in 0 until pending.length()) if (i != positions[hit]) next.put(pending.get(i))
        return next
    }

    fun stripOrphans(data: JSONObject): JSONObject {
        val matIds = idsOf(data.optJSONArray("materials"))
        val prodIds = idsOf(data.optJSONArray("products"))
        val finIds = idsOf(data.optJSONArray("finished"))
        data.put("bom", filterBy(filterBy(data.optJSONArray("bom"), "productId", prodIds), "materialId", matIds))
        data.put("productPlans", filterBy(data.optJSONArray("productPlans"), "productId", prodIds))
        data.put("production", filterBy(data.optJSONArray("production"), "productId", prodIds))
        data.put("composition", filterBy(data.optJSONArray("composition"), "finishedGoodId", finIds))
        data.put("monthlyPlans", filterBy(data.optJSONArray("monthlyPlans"), "finishedGoodId", finIds))
        data.put("openings", filterBy(data.optJSONArray("openings"), "materialId", matIds))
        data.put("productOpenings", filterBy(data.optJSONArray("productOpenings"), "productId", prodIds))
        data.put("finishedProduction", filterBy(data.optJSONArray("finishedProduction"), "finishedGoodId", finIds))
        data.put("sequenceShipments", filterBy(data.optJSONArray("sequenceShipments"), "productId", prodIds))
        data.put("sequenceScraps", filterBy(data.optJSONArray("sequenceScraps"), "productId", prodIds))
        data.put("sequenceDays", filterBy(data.optJSONArray("sequenceDays"), "productId", prodIds))
        data.put("sequencePlaceOpenings", filterBy(data.optJSONArray("sequencePlaceOpenings"), "productId", prodIds))
        // 없는 것과 빈 것은 다르다. 예전 서버는 리미트를 보내지 않으므로 빈 목록을 만들어 넣지 않는다.
        if (data.has("sequencePlaceLimits")) {
            data.put("sequencePlaceLimits", filterBy(data.optJSONArray("sequencePlaceLimits"), "productId", prodIds))
        }
        data.put("finishedSupport", filterBy(filterBy(data.optJSONArray("finishedSupport"), "finishedGoodId", finIds), "productId", prodIds))
        return data
    }

    private fun idsOf(arr: JSONArray?): Set<Long> {
        if (arr == null) return emptySet()
        return buildSet {
            for (i in 0 until arr.length()) {
                val id = arr.optJSONObject(i)?.optLong("id") ?: 0L
                if (id > 0) add(id)
            }
        }
    }

    private fun filterBy(arr: JSONArray?, key: String, keep: Set<Long>): JSONArray {
        val next = JSONArray()
        if (arr == null) return next
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            if (item.optLong(key) in keep) next.put(item)
        }
        return next
    }

    fun sameMovement(a: MovementKey, b: MovementKey): Boolean {
        val sameIdent = when {
            a.codeNo > 0 && b.codeNo > 0 -> a.codeNo == b.codeNo
            else -> a.materialId > 0 && a.materialId == b.materialId
        }
        return sameIdent &&
            a.type == b.type &&
            a.qty == b.qty &&
            a.occurredOn == b.occurredOn &&
            a.unitPrice == b.unitPrice
    }

    fun dropKinds(pending: JSONArray, kinds: Set<String>): JSONArray {
        val next = JSONArray()
        for (i in 0 until pending.length()) {
            val item = pending.optJSONObject(i) ?: continue
            if (item.optString("kind") !in kinds) next.put(item)
        }
        return next
    }

    fun dropAccepted(pending: JSONArray, accepted: JSONArray?): JSONArray {
        val uids = buildSet {
            if (accepted != null) for (i in 0 until accepted.length()) {
                accepted.optJSONObject(i)?.optString("clientUid")?.takeIf { it.isNotBlank() }?.let(::add)
            }
        }
        if (uids.isEmpty()) return pending
        val next = JSONArray()
        for (i in 0 until pending.length()) {
            val item = pending.optJSONObject(i) ?: continue
            if (item.optString("kind") in SENT_KINDS && item.optString("clientUid") in uids) continue
            next.put(item)
        }
        return next
    }

    private val SENT_KINDS = setOf(
        "movement", "production", "finished_production",
        "sequence_shipment", "sequence_scrap", "sequence_day", "place_limit", OpeningEdits.KIND
    )

    private fun JSONObject.toMovementKey() = MovementKey(
        codeNo = optInt("codeNo"),
        materialId = optLong("materialId"),
        type = optString("type"),
        qty = optDouble("qty"),
        occurredOn = optString("occurredOn"),
        unitPrice = optDouble("unitPrice")
    )
}
