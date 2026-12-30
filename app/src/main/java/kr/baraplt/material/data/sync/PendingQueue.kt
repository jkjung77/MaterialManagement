package kr.baraplt.material.data.sync

import org.json.JSONArray
import org.json.JSONObject

/** 보내는 동안에도 저장은 계속된다. 그 사이 바뀐 대기열과 전송 결과를 합치는 규칙. */
object PendingQueue {
    /**
     * [before]는 보내기 시작할 때의 대기열, [after]는 처리된 것을 뺀 나머지, [current]는 지금 저장된 대기열.
     * 처리된 것만 지금 대기열에서 빼므로 그 사이 새로 넣은 항목은 남는다.
     * 보내는 사이 사용자가 취소한 입출고가 서버에 들어갔으면 서버에서도 지우도록 삭제를 넣는다.
     */
    fun settle(before: JSONArray, after: JSONArray, current: JSONArray): JSONArray {
        val done = objects(before).toMutableList()
        objects(after).forEach { kept -> removeOne(done, kept) }
        val left = objects(current).toMutableList()
        val undo = mutableListOf<JSONObject>()
        done.forEach { item ->
            if (!removeOne(left, item) && item.optString("kind") == "movement") undo += deleteOf(item)
        }
        return toArray(left + undo)
    }

    /** [known]에 없는 항목이 [current]에 있으면, 서버 자료를 받는 사이 새로 저장한 것이 있다. */
    fun hasNew(known: JSONArray, current: JSONArray): Boolean {
        val rest = objects(known).toMutableList()
        return objects(current).any { !removeOne(rest, it) }
    }

    /** 앞에 같은 달 마감이 없는 「마감 해제」. 실적보다 먼저 보내야 마감된 달이라고 거절되지 않는다. */
    fun leadingReopens(pending: JSONArray): List<JSONObject> {
        val closed = HashSet<String>()
        return objects(pending).filter { item ->
            val month = item.optString("yearMonth")
            when (item.optString("kind")) {
                "close" -> {
                    closed += month
                    false
                }
                "reopen" -> month !in closed
                else -> false
            }
        }
    }

    fun without(pending: JSONArray, item: JSONObject): JSONArray {
        val left = objects(pending).toMutableList()
        removeOne(left, item)
        return toArray(left)
    }

    /** 서열장 이름을 고치면, 아직 안 보낸 서열 실적, 리미트, 시작재고, 새 서열장도 새 이름으로 보낸다. */
    fun renamePlace(pending: JSONArray, from: String, to: String): JSONArray = toArray(
        objects(pending).map { item ->
            if (item.optString("kind") in setOf("sequence_day", "place_limit", OpeningEdits.KIND, MasterEdits.KIND) && item.optString("placeName") == from) {
                JSONObject(item.toString()).put("placeName", to)
            } else {
                item
            }
        }
    )

    /** 번호를 바꾸면, 아직 안 보낸 항목도 새 번호로 보낸다. [target]은 자재·단품·완제품. */
    fun renumber(pending: JSONArray, target: String, from: Int, to: Int): JSONArray = toArray(
        objects(pending).map { item ->
            when {
                MasterEdits.ownerOf(item) == target && item.optInt("codeNo") == from -> JSONObject(item.toString()).put("codeNo", to)
                target == MasterEdits.MATERIAL && item.optString("kind") == "stocktake" -> JSONObject(item.toString()).also { copy ->
                    objects(copy.optJSONArray("counts") ?: JSONArray()).forEach {
                        if (it.optInt("codeNo") == from) it.put("codeNo", to)
                    }
                }
                else -> item
            }
        }
    )

    /** 여러 번호를 한꺼번에 바꾼다. 바뀐 번호가 다시 바뀌지 않게 음수로 옮겼다가 되돌린다. */
    fun renumberAll(pending: JSONArray, target: String, numbers: Map<Int, Int>): JSONArray {
        val away = numbers.entries.fold(pending) { queue, (from, to) -> renumber(queue, target, from, -to) }
        return numbers.values.fold(away) { queue, to -> renumber(queue, target, -to, to) }
    }

    /**
     * 지운 서열장이나 항목에 걸린, 아직 안 보낸 설정을 뺀다. 남겨 두면 서버가 거절해 쓸데없는 안내가 나온다.
     */
    fun dropSettings(pending: JSONArray, placeName: String = "", target: String = "", codeNo: Int = 0): JSONArray = toArray(
        objects(pending).filterNot {
            if (it.optString("kind") !in SETTING_KINDS) return@filterNot false
            (placeName.isNotBlank() && it.optString("placeName") == placeName) ||
                (codeNo > 0 && MasterEdits.ownerOf(it) == target && it.optInt("codeNo") == codeNo)
        }
    )

    private val SETTING_KINDS = setOf("place_limit", OpeningEdits.KIND, MasterEdits.KIND)

    private fun deleteOf(movement: JSONObject): JSONObject = JSONObject()
        .put("kind", "delete_movement")
        .put("id", 0)
        .put("clientUid", movement.optString("clientUid"))
        .put("materialId", movement.optLong("materialId"))
        .put("codeNo", movement.optInt("codeNo"))
        .put("type", movement.optString("type"))
        .put("qty", movement.optDouble("qty"))
        .put("unitPrice", movement.optDouble("unitPrice"))
        .put("occurredOn", movement.optString("occurredOn"))

    private fun removeOne(items: MutableList<JSONObject>, target: JSONObject): Boolean {
        val uid = target.optString("clientUid")
        val kind = target.optString("kind")
        val raw = target.toString()
        val at = items.indexOfFirst {
            if (uid.isNotBlank()) it.optString("clientUid") == uid && it.optString("kind") == kind
            else it.toString() == raw
        }
        if (at < 0) return false
        items.removeAt(at)
        return true
    }

    private fun objects(arr: JSONArray): List<JSONObject> = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }

    private fun toArray(items: List<JSONObject>): JSONArray = JSONArray().also { arr -> items.forEach { arr.put(it) } }
}
