package com.mamatiquest.app.models

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PartyGridLineTest {
    private val n = PartyGrid.SIZE

    @Test
    fun acceptsRowsColumnsDiagonalsBothWays() {
        assertTrue(PartyGrid.isStraightLine(listOf(0, 1, 2, 3)))
        assertTrue(PartyGrid.isStraightLine(listOf(3, 2, 1, 0)))
        assertTrue(PartyGrid.isStraightLine(listOf(0, n, 2 * n)))
        assertTrue(PartyGrid.isStraightLine(listOf(0, n + 1, 2 * n + 2)))
        assertTrue(PartyGrid.isStraightLine(listOf(n - 1, 2 * n - 2, 3 * n - 3)))
    }

    @Test
    fun rejectsScatteredWrappingAndOutOfRangeCells() {
        assertFalse(PartyGrid.isStraightLine(listOf(0, 1, 3)))           // gap
        assertFalse(PartyGrid.isStraightLine(listOf(0, 1, n + 2)))       // bends
        assertFalse(PartyGrid.isStraightLine(listOf(n - 2, n - 1, n)))   // wraps to next row
        assertFalse(PartyGrid.isStraightLine(listOf(0, 0, 0)))           // same cell
        assertFalse(PartyGrid.isStraightLine(listOf(n * n - 1, n * n)))  // off the grid
        assertFalse(PartyGrid.isStraightLine(listOf(5)))                 // too short
    }

    @Test
    fun locatedWordsAreStraightLines() {
        val grid = PartyGrid.make(listOf("CAT", "HORSE", "ZEBRA", "MONKEY"))
        for (word in grid.second) {
            val cells = PartyGrid.locate(word, grid.first) ?: continue
            assertTrue(word, PartyGrid.isStraightLine(cells))
        }
    }
}
