package kr.baraplt.material.data.sync

import kr.baraplt.material.data.BackupIo
import kr.baraplt.material.data.entity.MaterialEntity
import kr.baraplt.material.data.entity.ProductEntity
import kr.baraplt.material.data.repo.BackupBundle
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MadeLinkSyncTest {
    private val phone = BackupBundle(
        materials = listOf(material(1, 7)),
        products = listOf(product(1, 5, link = 1), product(2, 6))
    )

    @Test
    fun oldServerDoesNotEraseLink() {
        val snap = JSONObject(
            """{"materials":[{"id":90,"codeNo":7,"name":"m"}],"products":[{"id":50,"codeNo":5,"name":"p"},{"id":51,"codeNo":6,"name":"p"}]}"""
        )
        assertFalse(MadeLinkSync.known(snap))
        val kept = MadeLinkSync.keep(phone, BackupIo.fromJson(snap.toString()), MadeLinkSync.linkedCodes(phone))
        assertEquals(listOf(50L to 90L, 51L to 0L), kept.map { it.id to it.madeMaterialId })
        assertEquals("2026-12-01", kept[0].madeFrom)
    }

    @Test
    fun serverValueWinsWhenThisPhoneDidNotEdit() {
        val server = BackupBundle(materials = phone.materials, products = listOf(product(1, 5), product(2, 6, link = 1)))
        assertEquals(server.products, MadeLinkSync.keep(phone, server, emptySet()))
        assertTrue(MadeLinkSync.known(JSONObject(BackupIo.toJson(server))))
    }

    @Test
    fun unsentUnlinkIsKept() {
        val local = phone.copy(products = listOf(product(1, 5)))
        assertEquals(0L, MadeLinkSync.keep(local, phone, setOf(5)).first { it.codeNo == 5 }.madeMaterialId)
    }

    @Test
    fun onlyEditedPhoneSendsNoLink() {
        val sent = MadeLinkSync.stamp(
            JSONObject(BackupIo.toJson(phone.copy(products = listOf(product(1, 5), product(2, 6), product(3, 8, link = 1)))))
                .getJSONArray("products"),
            setOf(5)
        )
        val edited = sent.getJSONObject(0)
        assertTrue(edited.getBoolean("madeLinkEdited"))
        assertEquals(0L, edited.getLong("madeMaterialId"))
        assertFalse(sent.getJSONObject(1).has("madeMaterialId"))
        assertEquals(1L, sent.getJSONObject(2).getLong("madeMaterialId"))
        assertFalse(sent.getJSONObject(2).has("madeLinkEdited"))
    }

    @Test
    fun relinkWhileSendingStaysInQueue() {
        val first = MadeLinkSync.edit(5)
        val second = MadeLinkSync.edit(5)
        val left = PendingQueue.settle(JSONArray(listOf(first)), JSONArray(), JSONArray(listOf(first, second)))
        assertEquals(1, left.length())
        assertEquals(setOf(5), MadeLinkSync.codes(left))
    }

    private fun material(id: Long, code: Int) = MaterialEntity(id = id, codeNo = code, name = "m", unit = "ea", unitPrice = 0.0, updatedAt = 1)

    private fun product(id: Long, code: Int, link: Long = 0) = ProductEntity(
        id = id, codeNo = code, name = "p", updatedAt = 1,
        madeMaterialId = link, madeFrom = if (link == 0L) "" else "2026-12-01"
    )
}
