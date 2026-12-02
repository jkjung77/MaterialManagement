package kr.baraplt.material.domain

object ProductDeletePolicy {
    fun blockReason(
        productionCount: Int,
        finishedCount: Int,
        sequenceCount: Int = 0,
        scrapCount: Int = 0,
        supportCount: Int = 0
    ): String? = when {
        productionCount > 0 -> "생산실적을 먼저 지우세요"
        sequenceCount > 0 -> "단품출고(서열) 실적을 먼저 지우세요"
        scrapCount > 0 -> "서열 폐기 실적을 먼저 지우세요"
        finishedCount > 0 -> "완제품 구성에서 먼저 빼세요"
        supportCount > 0 -> "완제품 단품지원에서 먼저 빼세요"
        else -> null
    }
}
