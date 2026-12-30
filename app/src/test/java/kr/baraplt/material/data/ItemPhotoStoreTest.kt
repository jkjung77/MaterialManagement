package kr.baraplt.material.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ItemPhotoStoreTest {
    @Test
    fun saveMoveAndTombstoneKeepIndex() {
        val root = File.createTempFile("photos", "").apply {
            delete()
            mkdirs()
        }
        val store = ItemPhotoStore(root)
        store.saveJpeg("material", 1, byteArrayOf(1, 2, 3), updatedAt = 10)
        assertEquals(3, store.read("material", 1)?.size)
        store.move("material", 1, 2)
        assertNull(store.read("material", 1))
        assertEquals(3, store.read("material", 2)?.size)
        val moved = store.stamps().associateBy { it.codeNo }
        assertTrue(moved.getValue(1).deleted)
        assertFalse(moved.getValue(2).deleted)
        store.tombstone("material", 2, updatedAt = 30)
        assertNull(store.read("material", 2))
        assertTrue(store.stamps().first { it.codeNo == 2 }.deleted)
        root.deleteRecursively()
    }

    @Test
    fun photosFollowTheServerNumberWithoutDeletingTheOtherItem() {
        val root = File.createTempFile("photos", "").apply {
            delete()
            mkdirs()
        }
        val store = ItemPhotoStore(root)
        store.saveJpeg("product", 1, byteArrayOf(1), updatedAt = 10)
        store.saveJpeg("product", 2, byteArrayOf(2, 2), updatedAt = 10)
        store.renumber("product", mapOf(1 to 2, 2 to 8))
        assertNull(store.read("product", 1))
        assertEquals(1, store.read("product", 2)?.size)
        assertEquals(2, store.read("product", 8)?.size)
        // 삭제 표시가 남으면 서버에 있는 다른 항목의 사진이 지워진다.
        assertEquals(setOf(2, 8), store.stamps().map { it.codeNo }.toSet())
        assertFalse(store.stamps().any { it.deleted })
        store.forget("product", 8)
        assertEquals(listOf(2), store.stamps().map { it.codeNo })
        root.deleteRecursively()
    }
}
