package kr.baraplt.material.data

import kr.baraplt.material.data.entity.ProductEntity
import kr.baraplt.material.data.entity.SequencePlaceLimitEntity
import kr.baraplt.material.data.repo.BackupBundle
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupIoTest {
    @Test
    fun productMaterialLinkSurvivesBackup() {
        val product = ProductEntity(id = 3, codeNo = 5, name = "브라켓", madeMaterialId = 7, madeFrom = "2026-12-10", updatedAt = 1)
        val back = BackupIo.fromJson(BackupIo.toJson(BackupBundle(products = listOf(product))))
        assertEquals(product, back.products.single())
    }

    @Test
    fun placeLimitsSurviveBackup() {
        val limits = listOf(SequencePlaceLimitEntity(1, 2, 3, 0), SequencePlaceLimitEntity(2, 2, 4, 50))
        assertEquals(limits, BackupIo.fromJson(BackupIo.toJson(BackupBundle(sequencePlaceLimits = limits))).sequencePlaceLimits)
    }

    @Test
    fun oldBackupHasNoLink() {
        val back = BackupIo.fromJson("""{"products":[{"id":3,"codeNo":5,"name":"브라켓"}]}""")
        assertEquals(0L, back.products.single().madeMaterialId)
        assertEquals("", back.products.single().madeFrom)
    }
}
