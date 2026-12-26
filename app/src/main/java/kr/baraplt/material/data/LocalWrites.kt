package kr.baraplt.material.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 화면에서 저장하는 일(표 쓰기 + 대기열 넣기)과, 서버 자료로 표를 통째로 바꾸는 일이 겹치지 않게 한다.
 * 겹치면 방금 넣은 입고가 서버의 예전 자료에 덮여 사라진다. 통신 중에는 잡지 않는다.
 */
object LocalWrites {
    private val mutex = Mutex()

    suspend fun <T> run(block: suspend () -> T): T = mutex.withLock { block() }
}
