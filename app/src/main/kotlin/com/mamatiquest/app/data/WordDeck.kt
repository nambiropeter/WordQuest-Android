package com.mamatiquest.app.data

/**
 * Deals a theme's words out to its levels like a deck of cards, so word
 * search levels don't keep serving the same words — ported from iOS's
 * WordDeck.swift (same rules; like the rest of LevelCatalog, not bit-identical
 * output across platforms).
 *
 * The pool is shuffled once (seeded per theme) and levels draw from the front
 * in order. A word only comes back after every other word that fits the grid
 * has been used, from a fresh shuffle of the used pile. A level never repeats
 * a word from the level just before it, and never holds two words where one
 * sits inside the other (CAT with BOBCAT).
 */
object WordDeck {
    fun words(
        pool: List<String>,
        seed: Long,
        level: Int,
        gridSize: (Int) -> Int,
        wordCount: (Int) -> Int,
    ): List<String> {
        val unique = pool.distinct()
        if (unique.isEmpty() || level < 1) return emptyList()

        val rng = SeededGenerator(seed)
        val deck = rng.shuffled(unique).toMutableList()
        var previous: List<String> = emptyList()
        var current = mutableListOf<String>()

        for (l in 1..level) {
            val size = gridSize(l)
            val count = wordCount(l)
            current = mutableListOf()
            var index = 0
            var reshuffled = false

            while (current.size < count) {
                if (index >= deck.size) {
                    // Deck ran dry for this grid: reshuffle the used pile onto the back.
                    if (reshuffled) break
                    reshuffled = true
                    val inDeck = deck.toHashSet()
                    val used = unique.filter { it !in inDeck && it !in current }
                    if (used.isEmpty()) break
                    deck += rng.shuffled(used)
                    continue
                }
                val word = deck[index]
                val fits = word.length <= size &&
                    word !in previous &&
                    current.none { it.contains(word) || word.contains(it) }
                if (fits) {
                    current += word
                    deck.removeAt(index)
                } else {
                    index++
                }
            }
            previous = current
        }
        return current
    }
}
