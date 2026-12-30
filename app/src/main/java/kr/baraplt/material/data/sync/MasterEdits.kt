package kr.baraplt.material.data.sync

import kr.baraplt.material.data.entity.FinishedGoodEntity
import kr.baraplt.material.data.entity.MaterialEntity
import kr.baraplt.material.data.entity.ProductEntity
import kr.baraplt.material.data.repo.BackupBundle
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 기초정보는 고친 항목의 고친 칸만 서버에 보낸다.
 * 대기열에는 무엇을 고쳤는지만 남기고, 값은 보낼 때 이 폰에서 읽는다.
 */
object MasterEdits {
    const val KIND = "master_edit"

    /** 백업 복원처럼 이 폰의 기초정보를 통째로 올려야 할 때. */
    const val ALL = "all_masters"

    const val MATERIAL = "material"
    const val PRODUCT = "product"
    const val FINISHED = "finished"
    private const val PLACE = "place"
    private const val PRODUCT_PLAN = "product_plan"
    private const val FINISHED_PLAN = "finished_plan"
    private const val BOM = "bom"
    private const val COMPOSITION = "composition"
    private const val SUPPORT = "support"
    private val LINK = listOf("madeMaterialNo", "madeFrom")

    fun all(): JSONObject = JSONObject().put("kind", ALL)

    /** 이 대기 항목이 자재·단품·완제품 중 무엇의 번호를 쓰는지. */
    fun ownerOf(item: JSONObject): String = when (item.optString("kind")) {
        "movement", "delete_movement" -> MATERIAL
        "production", "sequence_shipment", "sequence_scrap", "sequence_day", "place_limit", MadeLinkSync.KIND -> PRODUCT
        "finished_production" -> FINISHED
        OpeningEdits.KIND -> if (item.optString("target") == MATERIAL) MATERIAL else PRODUCT
        KIND -> when (item.optString("target")) {
            MATERIAL -> MATERIAL
            PRODUCT, PRODUCT_PLAN -> PRODUCT
            FINISHED, FINISHED_PLAN -> FINISHED
            else -> ""
        }
        else -> ""
    }

    /** 저장 전후를 비교해 고친 항목과 칸을 찾는다. 지운 항목은 따로 보낸다. */
    fun changed(before: BackupBundle, after: BackupBundle): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        val wasMaterial = before.materials.associateBy { it.id }
        after.materials.forEach { now ->
            val was = wasMaterial[now.id]
            out += row(MATERIAL, was?.codeNo, now.codeNo, was?.let(::fields), fields(now), emptyList()) ?: return@forEach
        }
        val oldNo = before.materials.associate { it.id to it.codeNo }
        val newNo = after.materials.associate { it.id to it.codeNo }
        val wasProduct = before.products.associateBy { it.id }
        val oldBom = before.bom.sortedBy { it.sortOrder }.groupBy({ it.productId }) { it.materialId to it.usQty }
        val newBom = after.bom.sortedBy { it.sortOrder }.groupBy({ it.productId }) { it.materialId to it.usQty }
        after.products.forEach { now ->
            val was = wasProduct[now.id]
            val parts = if (same(oldBom[now.id], newBom[now.id])) emptyList() else listOf(BOM)
            // 연결한 자재의 번호만 바뀐 것은 연결을 고친 것이 아니다. 같은 자재면 새 번호로 비교한다.
            val old = was?.let { fields(it, if (it.madeMaterialId == now.madeMaterialId) newNo else oldNo) }
            out += row(PRODUCT, was?.codeNo, now.codeNo, old, fields(now, newNo), parts) ?: return@forEach
        }
        val wasFinished = before.finished.associateBy { it.id }
        val oldParts = before.composition.sortedBy { it.sortOrder }.groupBy({ it.finishedGoodId }) { Triple(it.productId, it.qty, it.placeId) }
        val newParts = after.composition.sortedBy { it.sortOrder }.groupBy({ it.finishedGoodId }) { Triple(it.productId, it.qty, it.placeId) }
        val oldHelp = before.finishedSupport.sortedBy { it.sortOrder }.groupBy({ it.finishedGoodId }) { it.productId to it.qty }
        val newHelp = after.finishedSupport.sortedBy { it.sortOrder }.groupBy({ it.finishedGoodId }) { it.productId to it.qty }
        after.finished.forEach { now ->
            val was = wasFinished[now.id]
            val parts = listOfNotNull(
                COMPOSITION.takeUnless { same(oldParts[now.id], newParts[now.id]) },
                SUPPORT.takeUnless { same(oldHelp[now.id], newHelp[now.id]) }
            )
            out += row(FINISHED, was?.codeNo, now.codeNo, was?.let(::fields), fields(now), parts) ?: return@forEach
        }
        val productNo = after.products.associate { it.id to it.codeNo }
        out += plans(
            PRODUCT_PLAN, productNo,
            before.productPlans.associate { (it.productId to it.yearMonth) to it.qty },
            after.productPlans.associate { (it.productId to it.yearMonth) to it.qty }
        )
        val finishedNo = after.finished.associate { it.id to it.codeNo }
        out += plans(
            FINISHED_PLAN, finishedNo,
            before.monthlyPlans.associate { (it.finishedGoodId to it.yearMonth) to it.qty },
            after.monthlyPlans.associate { (it.finishedGoodId to it.yearMonth) to it.qty }
        )
        // 이름 변경과 삭제는 서열장 수정(edit_place)으로 따로 보낸다.
        val wasPlace = before.sequencePlaces.associateBy { it.id }
        after.sequencePlaces.forEach { now ->
            val was = wasPlace[now.id]
            if (was == null || was.sortOrder != now.sortOrder || was.isActive != now.isActive) {
                out += JSONObject().put("kind", KIND).put("target", PLACE).put("placeName", now.name)
            }
        }
        return out
    }

    /**
     * 대기열에 넣는다. 번호를 바꾼 항목은 먼저 넣어 둔 대기 항목도 새 번호로 고친다.
     * 서버가 아는 번호는 처음 번호이므로, 보내기 전에 여러 번 바꿔도 `from`은 처음 것만 남긴다.
     */
    fun record(pending: JSONArray, edits: List<JSONObject>): JSONArray {
        var queue = pending
        edits.forEach { edit ->
            val from = edit.optInt("from")
            if (from > 0) {
                val target = edit.optString("target")
                if (serverNo(queue, target, from) != from || isNew(queue, target, from)) edit.remove("from")
                queue = PendingQueue.renumber(queue, target, from, edit.optInt("codeNo"))
            }
            queue.put(edit)
        }
        return queue
    }

    /** 서버가 아는 번호. 아직 안 보낸 번호 변경이 있으면 바꾸기 전 번호다. */
    fun serverNo(pending: JSONArray, target: String, codeNo: Int): Int =
        rows(pending, target, codeNo).map { it.optInt("from") }.firstOrNull { it > 0 } ?: codeNo

    /** 아직 서버에 올리지 않은 새 항목의 표시. 이미 올린 항목이면 빈 글자다. */
    fun newUid(pending: JSONArray, target: String, codeNo: Int): String =
        rows(pending, target, codeNo).firstOrNull { it.optBoolean("new") }?.optString("uid").orEmpty()

    /** 서버가 폰이 보낸 것과 다르게 정한 번호. 종류별로 폰의 번호 → 서버의 번호. */
    fun numbers(reply: JSONArray?): Map<String, Map<Int, Int>> {
        val rows = (0 until (reply?.length() ?: 0)).mapNotNull { reply?.optJSONObject(it) }
        return rows.filter { it.optInt("from") > 0 && it.optInt("to") > 0 }
            .groupBy { it.optString("target") }
            .mapValues { (_, mine) -> mine.associate { it.optInt("from") to it.optInt("to") } }
    }

    /** 보내는 사이 이 폰에서 새로 만든 항목이 서버가 정한 번호를 쓰고 있으면, 그 항목을 뒤 번호로 비켜 준다. */
    fun makeRoom(numbers: Map<Int, Int>, local: Set<Int>): Map<Int, Int> {
        var last = (local + numbers.values).maxOrNull() ?: 0
        return numbers + numbers.values.filter { it in local && it !in numbers.keys }.associateWith { ++last }
    }

    private fun isNew(pending: JSONArray, target: String, codeNo: Int) =
        rows(pending, target, codeNo).any { it.optBoolean("new") }

    private fun rows(pending: JSONArray, target: String, codeNo: Int) =
        of(pending).filter { it.optString("target") == target && it.optInt("codeNo") == codeNo }

    private fun of(pending: JSONArray): List<JSONObject> =
        (0 until pending.length()).mapNotNull { pending.optJSONObject(it) }.filter { it.optString("kind") == KIND }

    /** 새로 넣거나 고친 서열장 이름. */
    fun places(pending: JSONArray): Set<String> =
        of(pending).filter { it.optString("target") == PLACE }.map { it.optString("placeName") }.toSet()

    /** 서버에 보낼 내용. 값은 지금 이 폰에 있는 것이다. */
    fun body(pending: JSONArray, bundle: BackupBundle): JSONObject {
        val edits = of(pending)
        val links = MadeLinkSync.codes(pending)
        val materialNo = bundle.materials.associate { it.id to it.codeNo }
        val productNo = bundle.products.associate { it.id to it.codeNo }
        val placeName = bundle.sequencePlaces.associate { it.id to it.name }
        val materials = JSONArray()
        val products = JSONArray()
        val finished = JSONArray()
        val bom = JSONArray()
        val composition = JSONArray()
        val support = JSONArray()

        fun marks(target: String) = edits.filter { it.optString("target") == target }.groupBy { it.optInt("codeNo") }
        val materialMarks = marks(MATERIAL)
        bundle.materials.forEach { m ->
            materialMarks[m.codeNo]?.let { materials.put(send(m.id, m.codeNo, fields(m), it, emptyList())) }
        }
        val productMarks = marks(PRODUCT)
        bundle.products.forEach { p ->
            val mine = productMarks[p.codeNo].orEmpty()
            if (mine.isEmpty() && p.codeNo !in links) return@forEach
            products.put(send(p.id, p.codeNo, fields(p, materialNo), mine, if (p.codeNo in links) LINK else emptyList()))
            if (mine.any { BOM in names(it) }) {
                bom.put(lines(p.codeNo, bundle.bom.filter { it.productId == p.id }.mapNotNull { line ->
                    val no = materialNo[line.materialId] ?: return@mapNotNull null
                    JSONObject().put("codeNo", no).put("usQty", line.usQty).put("sortOrder", line.sortOrder)
                }))
            }
        }
        val finishedMarks = marks(FINISHED)
        bundle.finished.forEach { f ->
            val mine = finishedMarks[f.codeNo] ?: return@forEach
            finished.put(send(f.id, f.codeNo, fields(f), mine, emptyList()))
            if (mine.any { COMPOSITION in names(it) }) {
                composition.put(lines(f.codeNo, bundle.composition.filter { it.finishedGoodId == f.id }.mapNotNull { line ->
                    val no = productNo[line.productId] ?: return@mapNotNull null
                    JSONObject().put("codeNo", no).put("qty", line.qty).put("sortOrder", line.sortOrder)
                        .put("placeName", placeName[line.placeId].orEmpty())
                }))
            }
            if (mine.any { SUPPORT in names(it) }) {
                support.put(lines(f.codeNo, bundle.finishedSupport.filter { it.finishedGoodId == f.id }.mapNotNull { line ->
                    val no = productNo[line.productId] ?: return@mapNotNull null
                    JSONObject().put("codeNo", no).put("qty", line.qty).put("sortOrder", line.sortOrder)
                }))
            }
        }
        fun planRows(target: String, rows: List<Triple<Int?, String, Int>>): JSONArray {
            val wanted = edits.filter { it.optString("target") == target }
                .map { it.optInt("codeNo") to it.optString("yearMonth") }.toSet()
            return JSONArray(rows.filter { (no, month, _) -> no != null && (no to month) in wanted }.map { (no, month, qty) ->
                JSONObject().put("codeNo", no).put("yearMonth", month).put("qty", qty)
            })
        }
        val finishedNo = bundle.finished.associate { it.id to it.codeNo }
        val ids = mapOf(
            MATERIAL to bundle.materials.associate { it.codeNo to it.id },
            PRODUCT to bundle.products.associate { it.codeNo to it.id },
            FINISHED to bundle.finished.associate { it.codeNo to it.id }
        )
        val renumbers = edits.filter { it.optInt("from") > 0 }.map {
            JSONObject().put("id", ids[it.optString("target")]?.get(it.optInt("codeNo")) ?: 0L).put("target", it.optString("target")).put("from", it.optInt("from")).put("to", it.optInt("codeNo"))
        }
        return JSONObject()
            .put("renumbers", JSONArray(renumbers))
            .put("materials", materials).put("products", products).put("finished", finished)
            .put("bom", bom).put("composition", composition).put("support", support)
            .put("productPlans", planRows(PRODUCT_PLAN, bundle.productPlans.map { Triple(productNo[it.productId], it.yearMonth, it.qty) }))
            .put("monthlyPlans", planRows(FINISHED_PLAN, bundle.monthlyPlans.map { Triple(finishedNo[it.finishedGoodId], it.yearMonth, it.qty) }))
    }

    private fun fields(m: MaterialEntity): Map<String, Any> = mapOf(
        "name" to m.name, "unit" to m.unit, "packUnit" to m.packUnit, "unitPrice" to m.unitPrice,
        "safetyStock" to m.safetyStock, "leadTimeDays" to m.leadTimeDays, "note" to m.note,
        "isActive" to m.isActive, "barcode" to m.barcode
    )

    private fun fields(p: ProductEntity, materialNo: Map<Long, Int>): Map<String, Any> = mapOf(
        "name" to p.name, "sellPrice" to p.sellPrice, "isActive" to p.isActive, "barcode" to p.barcode,
        "safetyStock" to p.safetyStock, "madeMaterialNo" to (materialNo[p.madeMaterialId] ?: 0), "madeFrom" to p.madeFrom
    )

    private fun fields(f: FinishedGoodEntity): Map<String, Any> = mapOf(
        "name" to f.name, "sellPrice" to f.sellPrice, "isActive" to f.isActive, "barcode" to f.barcode
    )

    /** 순서 번호는 저장할 때 다시 매겨지므로 줄의 순서만 비교한다. */
    private fun <T> same(a: List<T>?, b: List<T>?) = a.orEmpty() == b.orEmpty()

    private fun row(
        target: String,
        oldNo: Int?,
        codeNo: Int,
        was: Map<String, Any>?,
        now: Map<String, Any>,
        parts: List<String>
    ): JSONObject? {
        val names = now.keys.filter { was == null || was[it] != now[it] } + parts
        val moved = oldNo != null && oldNo != codeNo
        if (names.isEmpty() && !moved) return null
        return JSONObject().put("kind", KIND).put("target", target).put("codeNo", codeNo).put("fields", JSONArray(names)).also {
            // 두 폰이 같은 번호로 만들어도 서버가 다른 항목인 것을 알 수 있게 표시를 붙인다.
            if (was == null) it.put("new", true).put("uid", UUID.randomUUID().toString())
            if (moved) it.put("from", oldNo)
        }
    }

    private fun plans(
        target: String,
        codes: Map<Long, Int>,
        before: Map<Pair<Long, String>, Int>,
        after: Map<Pair<Long, String>, Int>
    ): List<JSONObject> = after.filter { (key, qty) -> (before[key] ?: 0) != qty }.mapNotNull { (key, _) ->
        val no = codes[key.first] ?: return@mapNotNull null
        JSONObject().put("kind", KIND).put("target", target).put("codeNo", no).put("yearMonth", key.second)
    }

    private fun names(edit: JSONObject): Set<String> {
        val arr = edit.optJSONArray("fields") ?: return emptySet()
        return (0 until arr.length()).map { arr.optString(it) }.toSet()
    }

    private fun send(id: Long, codeNo: Int, values: Map<String, Any>, marks: List<JSONObject>, extra: List<String>): JSONObject {
        val made = marks.firstOrNull { it.optBoolean("new") }
        val isNew = made != null
        val wanted = marks.flatMap(::names).toSet() + extra
        val out = JSONObject().put("id", id).put("codeNo", codeNo)
        if (made != null) out.put("new", true).put("uid", made.optString("uid"))
        values.forEach { (key, value) -> if (isNew || key in wanted) out.put(key, value) }
        return out
    }

    private fun lines(codeNo: Int, rows: List<JSONObject>) = JSONObject().put("codeNo", codeNo).put("lines", JSONArray(rows))
}
