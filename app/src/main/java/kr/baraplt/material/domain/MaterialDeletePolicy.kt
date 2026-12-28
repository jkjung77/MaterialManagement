package kr.baraplt.material.domain

object MaterialDeletePolicy {
    fun blockReason(movementCount: Int, bomCount: Int, makerCount: Int = 0): String? = when {
        makerCount > 0 -> "이 자재를 만드는 단품에서 「자재 연결 끊기」를 먼저 하세요"
        movementCount > 0 -> "입출고 이력을 먼저 지우세요"
        bomCount > 0 -> "단품 투입자재에서 먼저 빼세요"
        else -> null
    }
}
