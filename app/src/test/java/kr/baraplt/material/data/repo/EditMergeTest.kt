package kr.baraplt.material.data.repo

import kr.baraplt.material.data.entity.MaterialEntity
import kr.baraplt.material.data.entity.ProductEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class EditMergeTest {
    @Test
    fun untouchedFieldsKeepWhatArrivedWhileTheFormWasOpen() {
        val opened = MaterialEntity(id = 1, codeNo = 1, name = "볼트", unit = "ea", unitPrice = 10.0)
        val now = MaterialEntity(id = 7, codeNo = 1, name = "볼트", unit = "ea", unitPrice = 12.0, note = "메모")
        val merged = EditMerge.material(opened, opened.copy(name = "볼트 M8"), now)
        assertEquals(now.copy(name = "볼트 M8"), merged)
    }

    @Test
    fun editedFieldWinsAndLinkStays() {
        val opened = ProductEntity(id = 1, codeNo = 1, name = "커버", sellPrice = 100.0)
        val now = opened.copy(sellPrice = 120.0, safetyStock = 5, madeMaterialId = 3, madeFrom = "2026-12-01")
        val merged = EditMerge.product(opened, opened.copy(sellPrice = 0.0), now)
        assertEquals(now.copy(sellPrice = 0.0), merged)
    }
}
