package kr.baraplt.material.domain

/** 생산해서 부품자재로 쓰는 단품. [Link.from] 날짜부터 생산한 수량은 단품 재고가 아니라 자재 재고로 들어간다. */
object MadeMaterial {
    data class Link(val productId: Long, val materialId: Long, val from: String)
    data class Line(val productId: Long, val materialId: Long, val workDate: String, val qty: Int)

    fun inflow(links: List<Link>, production: List<DatedQty>): List<Line> {
        if (links.isEmpty()) return emptyList()
        val byProduct = links.associateBy { it.productId }
        return production.mapNotNull { row ->
            val link = byProduct[row.ownerId] ?: return@mapNotNull null
            if (row.qty <= 0 || row.workDate < link.from) null
            else Line(row.ownerId, link.materialId, row.workDate, row.qty)
        }
    }

    /** 완성품도 이 단품 재고를 빼 가면, 재고가 자재로 넘어간 뒤라 음수가 된다. */
    fun blockReason(inFinished: Boolean, inOwnBom: Boolean): String? = when {
        inFinished -> "완제품 구성이나 단품지원에 들어간 단품입니다. 「이 단품 복사해서 새로 만들기」로 자재용 단품을 따로 만드세요"
        inOwnBom -> "이 단품의 투입자재에 들어 있는 자재와는 연결할 수 없습니다"
        else -> null
    }
}
