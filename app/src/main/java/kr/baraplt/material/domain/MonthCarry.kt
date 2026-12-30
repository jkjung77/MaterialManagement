package kr.baraplt.material.domain

object MonthCarry {
    /**
     * 서버가 보내지 않은 달만 이 폰 것을 남긴다.
     * [asked]는 서버에 달라고 한 달이다. 그 달이 비어서 왔으면 다른 폰에서 모두 지운 것이므로 남기지 않는다.
     */
    fun <T> keepOtherMonths(
        server: List<T>,
        local: List<T>,
        asked: String = "",
        monthOf: (T) -> String
    ): List<T> {
        val serverMonths = server.map(monthOf).toHashSet().apply { add(asked) }
        return server + local.filter { monthOf(it) !in serverMonths }
    }
}
