package com.mamatiquest.app.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Party modes layered on top of the original local multiplayer protocol —
 * mirrors iOS's `PartyModels.swift` byte-for-byte.
 *
 * Classic trivia keeps the original [MultiplayerMessage] cases so phones still
 * on an older WordQuest can play Classic with updated ones. The new modes
 * travel inside one extra case, `{"type":"party","party":{...}}`: older builds
 * can't decode that type and drop it, and the host only lets a party mode start
 * when every human said hello with `v >= PARTY_VERSION`. v3 adds Word Race
 * (see [PartyMode.minVersion]).
 */
const val PARTY_VERSION = 3

@Serializable
enum class PartyMode(val title: String, val subtitle: String) {
    @SerialName("classic") CLASSIC("Classic", "Everyone answers the same questions. Up to 8 players."),
    @SerialName("duel") DUEL("Duel", "1 vs 1 trivia: speed round, steal round, double-points final."),
    @SerialName("tug") TUG("Tug of War", "Two teams. Fast correct answers pull the rope to your side."),
    @SerialName("battle") BATTLE("Word Battle", "Two teams race to find words on one shared word search grid."),
    @SerialName("race") RACE("Word Race", "Every player for themselves on one word search grid. First to find a word scores it.");

    val isTeamMode get() = this == TUG || this == BATTLE

    /** Modes played on the shared word search grid (Word Battle, Word Race). */
    val isWordSearch get() = this == BATTLE || this == RACE

    /** Lowest `hello.v` a guest needs: a v2 build can't decode `"mode":"race"`. */
    val minVersion get() = if (this == RACE) 3 else 2

    /** Label for the room's mode picker, short enough for five segments. */
    val pickerTitle get() = when (this) {
        TUG -> "Tug"
        BATTLE -> "Battle"
        RACE -> "Race"
        else -> title
    }
}

@Serializable
data class PartyPlayer(
    val id: String,
    val name: String,
    val team: Int? = null,
    val bot: Boolean? = null,
) {
    val isBot get() = bot == true
    val teamIndex get() = team ?: 0
}

/** No default values on purpose: iOS requires every key, and kotlinx omits defaults when encoding. */
@Serializable
data class PartyStat(
    val playerId: String,
    var correct: Int,
    var answered: Int,
    var totalMs: Int,
    var bestStreak: Int,
    var steals: Int,
    var words: Int,
    var points: Int,
) {
    companion object {
        fun empty(id: String) = PartyStat(id, 0, 0, 0, 0, 0, 0, 0)
    }
}

/** One flat message; only the fields a given `type` uses are set (nulls are omitted on the wire). */
@Serializable
data class PartyMsg(
    val type: String,
    val players: List<PartyPlayer>? = null,
    val mode: PartyMode? = null,
    val themeIds: List<String>? = null,
    val draft: Boolean? = null,
    val playerId: String? = null,
    val team: Int? = null,
    val round: Int? = null,
    val roundKind: String? = null,
    val chooserId: String? = null,
    val themeId: String? = null,
    val seconds: Int? = null,
    val qid: Int? = null,
    val index: Int? = null,
    val count: Int? = null,
    val text: String? = null,
    val options: List<String>? = null,
    val multiplier: Int? = null,
    val choice: Int? = null,
    val elapsedMs: Int? = null,
    val correct: Int? = null,
    val picks: Map<String, Int>? = null,
    val gained: Map<String, Int>? = null,
    val scores: Map<String, Int>? = null,
    val streaks: Map<String, Int>? = null,
    val disabled: List<Int>? = null,
    val rope: Int? = null,
    val grid: List<String>? = null,
    val words: List<String>? = null,
    val word: String? = null,
    val cells: List<Int>? = null,
    val tag: String? = null,
    val stats: List<PartyStat>? = null,
    val winnerId: String? = null,
    val winnerTeam: Int? = null,
    val reason: String? = null,
)

enum class PartyRoundKind(val wire: String, val title: String, val blurb: String) {
    SPEED("speed", "Speed Round", "Both answer. Faster correct answers score more."),
    STEAL("steal", "Steal Round", "Buzz in first to answer. Miss it and your rival can steal."),
    FINAL("final", "Final Round", "Double points. Everything is on the line."),
    TUG("tug", "Tug of War", "Every correct answer pulls the rope your way.");

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: SPEED
    }
}

object PartyTeams {
    val colors = listOf("#118AB2", "#EF476F")
    val names = listOf("Blue Team", "Pink Team")
}

/** Word Race: one colour per player (by seat), for their found words. */
object PartyRacers {
    val colors = listOf("#118AB2", "#EF476F", "#06D6A0", "#FB8500", "#7209B7", "#E9C46A", "#2A9D8F", "#E76F51")
}

object PartyReactions {
    val all = listOf(
        "gg" to "GG", "nice" to "Nice!", "fast" to "Too fast",
        "close" to "So close", "whoa" to "Whoa", "again" to "Again!",
    )
    fun label(id: String) = all.firstOrNull { it.first == id }?.second ?: id
}

/** Word Battle grid — generated by the host, sent to guests as rows of letters. */
object PartyGrid {
    const val SIZE = 10
    private val directions = listOf(0 to 1, 0 to -1, 1 to 0, -1 to 0, 1 to 1, 1 to -1, -1 to 1, -1 to -1)

    fun make(pool: List<String>, count: Int = 12): Pair<List<String>, List<String>> {
        val candidates = pool.map { w -> w.uppercase().filter { it.isLetter() } }.toSet()
            .filter { it.length in 3..SIZE }.shuffled()
        val grid = Array(SIZE) { CharArray(SIZE) { ' ' } }
        val placed = mutableListOf<String>()
        for (word in candidates) {
            if (placed.size >= count) break
            // One word inside another (CAT, BOBCAT) would make the short one
            // findable in two places, so each grid keeps only one of them.
            if (placed.any { it.contains(word) || word.contains(it) }) continue
            for (attempt in 0 until 80) {
                val (dr, dc) = directions.random()
                val r0 = (0 until SIZE).random()
                val c0 = (0 until SIZE).random()
                val rEnd = r0 + dr * (word.length - 1)
                val cEnd = c0 + dc * (word.length - 1)
                if (rEnd !in 0 until SIZE || cEnd !in 0 until SIZE) continue
                val fits = word.indices.all { i ->
                    val ch = grid[r0 + dr * i][c0 + dc * i]
                    ch == ' ' || ch == word[i]
                }
                if (!fits) continue
                word.indices.forEach { i -> grid[r0 + dr * i][c0 + dc * i] = word[i] }
                placed += word
                break
            }
        }
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        val rows = grid.map { row -> String(row.map { if (it == ' ') alphabet.random() else it }.toCharArray()) }
        return rows to placed.sorted()
    }

    /**
     * True when [cells] run in one straight line (row, column or diagonal), each step to the
     * next neighbouring cell, all inside the grid. The host checks this so a claim can't pick
     * letters from anywhere. Mirrors iOS `PartyGrid.isStraightLine`.
     */
    fun isStraightLine(cells: List<Int>): Boolean {
        if (cells.size < 2 || cells.any { it !in 0 until SIZE * SIZE }) return false
        val dr = cells[1] / SIZE - cells[0] / SIZE
        val dc = cells[1] % SIZE - cells[0] % SIZE
        if (kotlin.math.abs(dr) > 1 || kotlin.math.abs(dc) > 1 || (dr == 0 && dc == 0)) return false
        for (i in 1 until cells.size) {
            if (cells[i] / SIZE != cells[i - 1] / SIZE + dr || cells[i] % SIZE != cells[i - 1] % SIZE + dc) return false
        }
        return true
    }

    fun spell(cells: List<Int>, rows: List<String>): String = buildString {
        for (idx in cells) {
            val r = idx / SIZE
            val c = idx % SIZE
            if (r < rows.size && c < rows[r].length) append(rows[r][c])
        }
    }

    fun locate(word: String, rows: List<String>): List<Int>? {
        for (r in 0 until SIZE) for (c in 0 until SIZE) for ((dr, dc) in directions) {
            val cells = mutableListOf<Int>()
            for (i in word.indices) {
                val rr = r + dr * i
                val cc = c + dc * i
                if (rr !in 0 until SIZE || cc !in 0 until SIZE || rr >= rows.size || cc >= rows[rr].length || rows[rr][cc] != word[i]) break
                cells += rr * SIZE + cc
            }
            if (cells.size == word.length) return cells
        }
        return null
    }
}
