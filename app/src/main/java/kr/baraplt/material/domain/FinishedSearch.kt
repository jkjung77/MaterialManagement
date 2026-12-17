package kr.baraplt.material.domain

object FinishedSearch {
    data class Part(
        val codeNo: Int,
        val name: String,
        val barcode: String = "",
        val place: String = ""
    )

    fun partsOf(
        item: FinishedSnapshot,
        products: List<ProductSnapshot>,
        placeNames: Map<Long, String>
    ): List<Part> {
        val byId = products.associateBy { it.id }
        return item.productIds.mapIndexed { index, id ->
            val product = byId[id]
            val stored = item.productNames.getOrNull(index).orEmpty().substringBefore(" ·").trim()
            Part(
                codeNo = product?.codeNo ?: 0,
                name = product?.name ?: stored,
                barcode = product?.barcode.orEmpty(),
                place = placeNames[item.placeIds.getOrNull(index) ?: 0L].orEmpty()
            )
        }
    }

    fun matches(codeNo: Int, name: String, barcode: String, parts: List<Part>, raw: String): Boolean {
        if (ItemMatch.matches(codeNo, name, raw, barcode)) return true
        val query = raw.trim()
        if (query.isEmpty()) return false
        return parts.any { part ->
            ItemMatch.matches(part.codeNo, part.name, query, part.barcode) ||
                (part.place.isNotBlank() && part.place.contains(query, true))
        }
    }
}
