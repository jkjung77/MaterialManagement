package kr.baraplt.material.data.sync

import kr.baraplt.material.data.entity.ProductEntity
import kr.baraplt.material.data.repo.BackupBundle
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 단품과 자재의 연결이 동기화 중에 사라지지 않게 하는 규칙.
 * 이 폰에서 연결하거나 끊은 단품은 서버가 받을 때까지 대기열에 [KIND]로 남긴다.
 */
object MadeLinkSync {
    const val KIND = "edit_link"
    private const val FIELD = "madeMaterialId"

    fun edit(codeNo: Int): JSONObject = JSONObject()
        .put("kind", KIND)
        .put("clientUid", UUID.randomUUID().toString())
        .put("codeNo", codeNo)

    fun edits(pending: JSONArray): List<JSONObject> =
        (0 until pending.length()).mapNotNull { pending.optJSONObject(it) }.filter { it.optString("kind") == KIND }

    fun codes(pending: JSONArray): Set<Int> = edits(pending).map { it.optInt("codeNo") }.toSet()

    /** 예전 서버는 연결을 모르고 보내지도 않는다. 그 자료를 「연결 없음」으로 읽으면 안 된다. */
    fun known(snap: JSONObject): Boolean {
        val products = snap.optJSONArray("products") ?: return false
        return (0 until products.length()).any { products.optJSONObject(it)?.has(FIELD) == true }
    }

    /**
     * 이 폰에서 고치지 않은 「연결 없음」은 보내지 않는다. 다른 폰이 연결한 것을 아직 못 받았을 수 있다.
     * 고친 단품에는 표시를 달아 서버가 그대로 받게 한다.
     */
    fun stamp(products: JSONArray, edited: Set<Int>): JSONArray {
        for (i in 0 until products.length()) {
            val item = products.optJSONObject(i) ?: continue
            if (item.optInt("codeNo") in edited) {
                item.put("madeLinkEdited", true)
            } else if (item.optLong(FIELD) == 0L) {
                item.remove(FIELD)
                item.remove("madeFrom")
            }
        }
        return products
    }

    /** 받은 자료에 [codes] 단품의 연결만 이 폰 값으로 잇는다. 받으면 id가 바뀌므로 번호로 찾는다. */
    fun keep(before: BackupBundle, incoming: BackupBundle, codes: Set<Int>): List<ProductEntity> {
        if (codes.isEmpty()) return incoming.products
        val materialCode = before.materials.associate { it.id to it.codeNo }
        val materialId = incoming.materials.associate { it.codeNo to it.id }
        val local = before.products.associateBy { it.codeNo }
        return incoming.products.map { item ->
            val mine = local[item.codeNo]?.takeIf { item.codeNo in codes } ?: return@map item
            if (mine.madeMaterialId == 0L) return@map item.copy(madeMaterialId = 0, madeFrom = "")
            val target = materialCode[mine.madeMaterialId]?.let { materialId[it] } ?: return@map item
            item.copy(madeMaterialId = target, madeFrom = mine.madeFrom)
        }
    }

    fun linkedCodes(bundle: BackupBundle): Set<Int> =
        bundle.products.filter { it.madeMaterialId != 0L }.map { it.codeNo }.toSet()
}
