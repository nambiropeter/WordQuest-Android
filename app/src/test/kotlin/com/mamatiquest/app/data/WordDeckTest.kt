package com.mamatiquest.app.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WordDeckTest {
    private val themes = listOf("animals", "food", "geography", "history", "movies", "music", "science", "sports")

    private fun pool(theme: String): List<String> =
        Json.decodeFromString(File("src/main/assets/content/words_$theme.json").readText())

    @Test
    fun everyLevelGetsFreshWords() {
        for (theme in themes) {
            val pool = pool(theme)
            assertEquals("$theme has duplicate words", pool.size, pool.toSet().size)
            var previous = emptySet<String>()
            val lastSeen = HashMap<String, Int>()
            for (level in 1..LevelCatalog.TOTAL_LEVELS) {
                val words = WordDeck.words(
                    pool, theme.hashCode().toLong(), level,
                    LevelCatalog::wordSearchGridSize, LevelCatalog::wordSearchWordCount,
                )
                assertEquals("$theme L$level word count", LevelCatalog.wordSearchWordCount(level), words.size)
                assertEquals("$theme L$level repeats a word", words.size, words.toSet().size)
                assertTrue("$theme L$level shares words with L${level - 1}", words.none { it in previous })
                assertTrue("$theme L$level word too long", words.all { it.length <= LevelCatalog.wordSearchGridSize(level) })
                for (a in words) for (b in words) if (a != b) assertTrue("$theme L$level: $b inside $a", !a.contains(b))
                // A word may only come back once most of the pool has been used.
                for (w in words) {
                    lastSeen[w]?.let { assertTrue("$theme L$level: $w back after ${level - it}", level - it > 1) }
                    lastSeen[w] = level
                }
                previous = words.toSet()
            }
            // Early levels (all 8x8): no repeats until the short-word pool runs out.
            val early = (1..20).flatMap {
                WordDeck.words(pool, theme.hashCode().toLong(), it, LevelCatalog::wordSearchGridSize, LevelCatalog::wordSearchWordCount)
            }
            assertEquals("$theme repeats inside levels 1-20", early.size, early.toSet().size)
        }
    }
}
