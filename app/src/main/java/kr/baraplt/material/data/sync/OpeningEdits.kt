package kr.baraplt.material.data.sync

import kr.baraplt.material.data.repo.BackupBundle
import org.json.JSONObject
import java.util.UUID

/**
 * 시작재고는 고친 것만 서버에 보낸다.
 * 폰이 가진 것을 통째로 보내면, 아직 맞추지 않은 폰이 이름만 고쳐 저장해도 다른 폰이 넣은 시작재고가 예전 값으로 돌아간다.
 */
object OpeningEdits {
    const val KIND = "opening_edit"

    /** 백업 복원처럼 이 폰의 시작재고를 통째로 올려야 할 때. */
    const val ALL = "all_openings"

    fun all(): JSONObject = JSONObject().put("kind", ALL)

    /** 저장 전후를 비교해 바뀐 시작재고. 없던 것과 0은 같다. */
    fun changed(before: BackupBundle, after: BackupBundle): List<JSONObject> {
        val materialCode = after.materials.associate { it.id to it.codeNo }
        val productCode = after.products.associate { it.id to it.codeNo }
        val placeName = after.sequencePlaces.associate { it.id to it.name }
        val materials = diff(
            before.openings.associate { (it.materialId to it.yearMonth) to it.qty },
            after.openings.associate { (it.materialId to it.yearMonth) to it.qty }
        ).mapNotNull { (key, qty) ->
            val code = materialCode[key.first] ?: return@mapNotNull null
            edit("material", code, key.second, qty).put("materialId", key.first)
        }
        val products = diff(
            before.productOpenings.associate { (it.productId to it.yearMonth) to it.qty.toDouble() },
            after.productOpenings.associate { (it.productId to it.yearMonth) to it.qty.toDouble() }
        ).mapNotNull { (key, qty) ->
            val code = productCode[key.first] ?: return@mapNotNull null
            edit("product", code, key.second, qty).put("productId", key.first)
        }
        val places = diff(
            before.sequencePlaceOpenings.associate { Triple(it.placeId, it.productId, it.yearMonth) to it.qty.toDouble() },
            after.sequencePlaceOpenings.associate { Triple(it.placeId, it.productId, it.yearMonth) to it.qty.toDouble() }
        ).mapNotNull { (key, qty) ->
            val name = placeName[key.first] ?: return@mapNotNull null
            val code = productCode[key.second] ?: return@mapNotNull null
            edit("place", code, key.third, qty).put("productId", key.second).put("placeName", name)
        }
        return materials + products + places
    }

    private fun <K> diff(before: Map<K, Double>, after: Map<K, Double>): Map<K, Double> =
        (before.keys + after.keys)
            .filter { kotlin.math.abs((before[it] ?: 0.0) - (after[it] ?: 0.0)) > 0.0001 }
            .associateWith { after[it] ?: 0.0 }

    private fun edit(target: String, codeNo: Int, yearMonth: String, qty: Double) = JSONObject()
        .put("kind", KIND)
        .put("clientUid", UUID.randomUUID().toString())
        .put("target", target)
        .put("codeNo", codeNo)
        .put("yearMonth", yearMonth)
        .put("qty", qty)
}
