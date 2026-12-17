package kr.baraplt.material.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FinishedSearchTest {
    private val bolt = FinishedSearch.Part(codeNo = 15, name = "브라켓", barcode = "BR15", place = "울산")

    @Test
    fun findsFinishedByNameNumberAndBarcode() {
        assertTrue(FinishedSearch.matches(3, "A1SPK", "FG3", listOf(bolt), ""))
        assertTrue(FinishedSearch.matches(3, "A1SPK", "FG3", listOf(bolt), "spk"))
        assertTrue(FinishedSearch.matches(3, "A1SPK", "FG3", listOf(bolt), "NO.3"))
        assertTrue(FinishedSearch.matches(3, "A1SPK", "FG3", listOf(bolt), "fg3"))
        assertFalse(FinishedSearch.matches(13, "A1SPK", "FG3", listOf(bolt), "3"))
        assertFalse(FinishedSearch.matches(3, "A1SPK", "FG3", listOf(bolt), "FG9"))
    }

    @Test
    fun findsFinishedByComponentNameNumberBarcodeOrPlace() {
        assertTrue(FinishedSearch.matches(3, "A1SPK", "", listOf(bolt), "브라켓"))
        assertTrue(FinishedSearch.matches(3, "A1SPK", "", listOf(bolt), "15"))
        assertTrue(FinishedSearch.matches(3, "A1SPK", "", listOf(bolt), "BR15"))
        assertTrue(FinishedSearch.matches(3, "A1SPK", "", listOf(bolt), "울산"))
        assertFalse(FinishedSearch.matches(3, "A1SPK", "", listOf(bolt), "경주"))
        assertFalse(FinishedSearch.matches(13, "A1SPK", "", listOf(bolt), "1"))
    }
}
